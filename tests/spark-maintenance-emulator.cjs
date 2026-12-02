"use strict";
const assert=require("node:assert/strict");
const {spawnSync}=require("node:child_process");
const path=require("node:path");
const {initializeApp,deleteApp}=require("firebase-admin/app");
const {getFirestore,Timestamp}=require("firebase-admin/firestore");
const {utcDay,dayWindow}=require("./spark-retention.cjs");
const project="demo-sequmio";
if(!process.env.FIRESTORE_EMULATOR_HOST)throw Error("Refusing to test outside Firestore emulator");
const app=initializeApp({projectId:project});
const db=getFirestore(app);
const ownerUid="spark-owner",appId="com.spark.test";
function maintenance(...args) {
  const result=spawnSync(process.execPath,[path.join(__dirname,"spark-maintenance.cjs"),"--project="+project,
    "--max-reads=1500","--max-writes=400",...args],{encoding:"utf8",timeout:120000});
  assert.equal(result.status,0,result.stdout+"\n"+result.stderr);
  console.log(result.stdout);
}
async function main(){
  const now=new Date();
  const old=utcDay(now,92), recent=utcDay(now,1);
  const reportDate=Timestamp.fromDate(new Date(+dayWindow(old).start+3600000));
  const record=(id,at)=>({ownerUid,appId,testerUid:"spark-tester",runId:id,status:"PASS",endedAt:at});
  const batch=db.batch();
  // 205 cases exercise a projected snapshot cursor across the 200-record scan boundary.
  for(let i=0;i<205;i++)batch.set(db.collection("testRuns").doc("spark-old-"+i),record("run-"+i,reportDate));
  batch.set(db.collection("testRuns").doc("spark-recent"),record("recent",Timestamp.fromDate(dayWindow(recent).start)));
  const image=(id,at)=>({reportId:id,ownerUid,appId,testerUid:"spark-tester",createdAt:at,imageBase64:"/9j/2Q=="});
  batch.set(db.collection("runEvidence").doc("spark-old-0"),image("spark-old-0",reportDate));
  batch.set(db.collection("runEvidence").doc("spark-old-1"),image("spark-old-1",Timestamp.now()));
  batch.set(db.collection("runEvidence").doc("spark-recent"),image("spark-recent",Timestamp.now()));
  const progress=db.doc("users/spark-tester/qaProgress/"+appId);
  batch.set(progress,{days:[recent]});
  await batch.commit();
  const summary=db.doc("dailyReports/"+ownerUid+"_"+appId+"_"+old);
  const marker=db.doc("sparkMaintenanceDays/"+old);
  const oldCases=()=>db.collection("testRuns").where("ownerUid","==",ownerUid).where("endedAt","==",reportDate).get();
  maintenance("--max-deletes=9");
  assert.equal((await oldCases()).size,205);
  assert.equal((await summary.get()).exists,false);
  assert.equal((await marker.get()).exists,false);
  assert.equal((await db.doc("runEvidence/spark-old-0").get()).exists,true);
  console.log("PASS | dry-run has no writes or deletes");
  maintenance("--apply","--confirm-project="+project,"--max-deletes=9");
  const remaining=(await oldCases()).size;
  assert.ok(remaining>0&&remaining<205);
  assert.equal((await summary.get()).get("total"),205);
  assert.equal((await marker.get()).get("caseCount"),205);
  assert.equal((await db.doc("runEvidence/spark-old-0").get()).exists,false);
  console.log("PASS | full aggregate sealed before bounded partial deletion");
  maintenance("--apply","--confirm-project="+project,"--max-deletes=1000");
  assert.equal((await oldCases()).size,0);
  assert.equal((await summary.get()).get("total"),205);
  assert.equal((await db.doc("runEvidence/spark-old-1").get()).exists,false);
  assert.equal((await db.doc("runEvidence/spark-recent").get()).exists,true);
  assert.equal((await db.doc("testRuns/spark-recent").get()).exists,true);
  assert.deepEqual((await progress.get()).get("days"),[recent]);
  console.log("PASS | resume keeps historical aggregate, recent records and private progress");
}
main().catch(error=>{console.error(error);process.exitCode=1;}).finally(()=>deleteApp(app));
