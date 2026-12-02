"use strict";
const { initializeApp, applicationDefault } = require("firebase-admin/app");
const { getFirestore, Timestamp, FieldValue } = require("firebase-admin/firestore");
const { dayWindow, utcDay, summarize, parseOptions, retentionEligible } = require("./spark-retention.cjs");

async function main() {
  const options = parseOptions(process.argv.slice(2));
  initializeApp({ projectId: options.project, credential: applicationDefault() });
  const db = getFirestore();
  const now = new Date();
  const day = options.day || utcDay(now,1);
  const reportCutoff = utcDay(now,90);
  const evidenceCutoff = new Date(+now - 30*86400000);
  if (day >= utcDay(now)) throw Error("Only completed UTC days can be summarized");
  const used = {reads:0,writes:0,deletes:0};
  const remaining = kind => options["max"+kind[0].toUpperCase()+kind.slice(1)]-used[kind];
  const ts = date => Timestamp.fromDate(date);
  const stamp = () => FieldValue.serverTimestamp();
  const reportFields = ["endedAt","ownerUid","appId","testerUid","runId","status","deviceManufacturer","deviceModel","androidApi"];
  // Budget estimates count returned documents (minimum one per query), not
  // index entry reads or transaction retries. Leave headroom in Spark.
  async function readQuery(query, limit) {
    const n = Math.min(limit,remaining("reads"));
    if (n < 1) throw Error("Read budget exhausted");
    const snap = await query.limit(n).get();
    used.reads += Math.max(1,snap.size);
    return snap;
  }
  async function readDoc(ref) {
    if(remaining("reads")<1)throw Error("Read budget exhausted");
    const doc=await ref.get();used.reads++;return doc;
  }
  const markerRef = d => db.collection("sparkMaintenanceDays").doc(d);
  function dayQuery(d) {
    const {start,end}=dayWindow(d);
    return db.collection("testRuns").where("endedAt",">=",ts(start))
      .where("endedAt","<",ts(end)).orderBy("endedAt");
  }
  async function scanDay(d) {
    const rows=[];
    const query=dayQuery(d).select(...reportFields);
    let cursor=null;
    for(;;) {
      if(remaining("reads")<1)throw Error("Cannot prove a complete UTC day within read budget");
      const limit=Math.min(200,remaining("reads"));
      const page=await readQuery(cursor?query.startAfter(cursor):query,limit);
      rows.push(...page.docs.map(doc=>doc.data()));
      if(page.size<limit)return rows;
      cursor=page.docs[page.docs.length-1];
    }
  }
  async function saveDay(d,seal) {
    const marker=await readDoc(markerRef(d));
    // Once sealed, never overwrite a historical digest from partially deleted rows.
    if(marker.exists){console.log("Already sealed UTC day",d);return true;}
    const rows=await scanDay(d);
    const digests=summarize(rows,d);
    const count=digests.length+(seal?1:0);
    if(count>Math.min(remaining("writes"),450))throw Error("Complete digest exceeds safe write budget");
    console.log("Complete UTC day",d,"cases",rows.length,"digests",digests.length,"seal",seal);
    if(!options.apply){used.writes+=count;return true;}
    const batch=db.batch();
    for(const {id,...summary} of digests) {
      batch.set(db.collection("dailyReports").doc(id),{
        ...summary,createdAt:ts(dayWindow(d).end),generatedAt:stamp(),sparkComplete:true
      },{merge:true});
    }
    if(seal)batch.set(markerRef(d),{dayUtc:d,caseCount:rows.length,sealedAt:stamp()});
    if(count)await batch.commit();
    used.writes+=count;
    return true;
  }
  async function deleteExpiredEvidence() {
    while(remaining("deletes")>0&&remaining("reads")>0) {
      const query=db.collection("runEvidence").where("createdAt","<",ts(evidenceCutoff))
        .orderBy("createdAt").select("createdAt");
      const page=await readQuery(query,Math.min(200,remaining("deletes")));
      if(page.empty)return;
      console.log("Expired evidence candidates",page.size);
      used.deletes+=page.size;
      if(!options.apply)return;
      const batch=db.batch();for(const doc of page.docs)batch.delete(doc.ref);
      await batch.commit();
    }
  }
  async function deleteOldReports() {
    while(remaining("deletes")>=2&&remaining("reads")>1&&remaining("writes")>0) {
      const oldest=await readQuery(db.collection("testRuns").where("endedAt","<",ts(dayWindow(reportCutoff).start))
        .orderBy("endedAt").select("endedAt"),1);
      if(oldest.empty)return;
      const d=oldest.docs[0].get("endedAt").toDate().toISOString().slice(0,10);
      if(!retentionEligible(d,reportCutoff))throw Error("Unsafe cutoff");
      await saveDay(d,true);
      // Each batch atomically removes the report and its corresponding image,
      // even if the image was shared later. Never query imageBase64.
      const page=await readQuery(dayQuery(d).select("endedAt"),Math.min(200,Math.floor(remaining("deletes")/2)));
      if(page.empty)return;
      console.log("Expired case candidates",page.size,"UTC day",d);
      used.deletes+=page.size*2;
      if(!options.apply)return;
      const batch=db.batch();
      for(const doc of page.docs){batch.delete(db.collection("runEvidence").doc(doc.id));batch.delete(doc.ref);}
      await batch.commit();
    }
  }
  console.log(options.apply?"APPLY":"DRY RUN",options.project,day);
  // Recompute yesterday; operators can rerun --day for late arrivals while raw reports remain.
  await saveDay(day,retentionEligible(day,reportCutoff));
  await deleteExpiredEvidence();
  await deleteOldReports();
  console.log("Estimated document operation budget used",JSON.stringify(used));
}
main().catch(error=>{console.error(error.message);process.exitCode=1;});
