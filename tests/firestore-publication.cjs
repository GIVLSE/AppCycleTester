const fs = require("node:fs");
const assert = require("node:assert/strict");
const { initializeTestEnvironment, assertSucceeds, assertFails } =
  require("@firebase/rules-unit-testing");

async function main() {
  const env = await initializeTestEnvironment({
    projectId: "demo-sequmio",
    firestore: { rules: fs.readFileSync("firestore.rules", "utf8") }
  });
  let count = 0;
  async function check(name, fn) {
    await fn();
    console.log("PASS | " + name);
    count++;
  }
  try {
    await env.clearFirestore();
    const dev = env.authenticatedContext("developer").firestore();
    const other = env.authenticatedContext("other").firestore();
    const guest = env.unauthenticatedContext().firestore();
    const pkg = "com.example.test";
    const path = "apps/" + pkg;
    const scenario = JSON.stringify({test: "First publication atomic transaction fixture"});
    const app = {
      packageName: pkg, name: "QA App", description: "Test fixture",
      ownerUid: "developer", ownerName: "Developer",
      googleGroupUrl: "https://groups.google.com/g/test",
      optInUrl: "https://play.google.com/apps/testing/" + pkg,
      playStoreUrl: "https://play.google.com/store/apps/details?id=" + pkg,
      scenarioJson: scenario, status: "published", updatedAt: new Date(),
      scenarioVersion: 1
    };
    const snapshot = version => ({
      ownerUid: "developer", appId: pkg, version,
      scenarioJson: scenario, suiteNames: ["Smoke"], updatedAt: new Date()
    });
    await check("PUB-01 authenticated missing document get", async () => {
      const doc = await assertSucceeds(dev.doc(path).get());
      assert.equal(doc.exists, false);
    });
    await check("PUB-02 guest missing document denied", () =>
      assertFails(guest.doc(path).get()));
    await check("PUB-03 first publication transaction with version snapshot", () =>
      assertSucceeds(dev.runTransaction(async tx => {
        const existing = await tx.get(dev.doc(path));
        assert.equal(existing.exists, false);
        tx.set(dev.doc(path), app);
        tx.set(dev.doc(path + "/scenarioVersions/v000001"), snapshot(1));
      })));
    await check("PUB-04 published listing visible to guest", () =>
      assertSucceeds(guest.doc(path).get()));
    await check("PUB-05 owner reads first scenario version", () =>
      assertSucceeds(dev.doc(path + "/scenarioVersions/v000001").get()));
    await check("PUB-06 other user cannot overwrite listing", () =>
      assertFails(other.doc(path).set({...app, ownerUid: "other"})));
    await check("PUB-07 owner can publish version 2 atomically", () =>
      assertSucceeds(dev.runTransaction(async tx => {
        const doc = await tx.get(dev.doc(path));
        assert.equal(doc.data().scenarioVersion, 1);
        tx.update(dev.doc(path), {scenarioVersion: 2, updatedAt: new Date()});
        tx.set(dev.doc(path + "/scenarioVersions/v000002"), snapshot(2));
      })));
    await check("PUB-08 owner unpublishes", () =>
      assertSucceeds(dev.doc(path).update({status: "draft"})));
    await check("PUB-09 other user cannot read existing draft", () =>
      assertFails(other.doc(path).get()));
    await check("PUB-10 guest cannot read existing draft", () =>
      assertFails(guest.doc(path).get()));
    await check("PUB-11 owner can read existing draft", () =>
      assertSucceeds(dev.doc(path).get()));
    await check("PUB-12 other user cannot list private drafts", () =>
      assertFails(other.collection("apps").where("status", "==", "draft").get()));
    await check("ICON-01 owner adds optional icon", () =>
      assertSucceeds(dev.doc(path).update({iconPng: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB"})));
    await check("ICON-02 nonowner cannot change icon", () =>
      assertFails(other.doc(path).update({iconPng: "different"})));
    await check("ICON-03 oversized icon rejected", () =>
      assertFails(dev.doc(path).update({iconPng: "A".repeat(65537)})));
    await check("ICON-04 non-string icon rejected", () =>
      assertFails(dev.doc(path).update({iconPng: 123})));
    await check("ICON-05 published icon readable by guest", async () => {
      await assertSucceeds(dev.doc(path).update({status: "published"}));
      const doc = await assertSucceeds(guest.doc(path).get());
      assert.equal(doc.get("iconPng"), "iVBORw0KGgoAAAANSUhEUgAAAAEAAAAB");
    });
    const membership = {userUid: "other", packageName: pkg, selfConfirmed: true, joinedAt: new Date()};
    await check("QA-01 tester joins", () =>
      assertSucceeds(other.doc("memberships/other_" + pkg).set(membership)));
    const query = db => db.collection("memberships")
      .where("packageName", "==", pkg).where("selfConfirmed", "==", true);
    await check("QA-02 listing owner can query confirmed memberships", async () => {
      const result = await assertSucceeds(query(dev).get());
      assert.equal(result.size, 1);
    });
    const stranger = env.authenticatedContext("stranger").firestore();
    await check("QA-03 other developer cannot query memberships", () => assertFails(query(stranger).get()));
    await check("QA-04 guest cannot query memberships", () => assertFails(query(guest).get()));
    await check("QA-05 owner cannot list unrestricted memberships", () =>
      assertFails(dev.collection("memberships").get()));
    await check("QA-06 owner cannot modify tester membership", () =>
      assertFails(dev.doc("memberships/other_" + pkg).delete()));
    await check("QA-07 tester can still read own membership", () =>
      assertSucceeds(other.doc("memberships/other_" + pkg).get()));
    await env.withSecurityRulesDisabled(async context => {
      const db = context.firestore();
      await db.doc("testRuns/failed-case").set({ownerUid:"developer",testerUid:"other",appId:pkg,status:"FAIL"});
      await db.doc("testRuns/passed-case").set({ownerUid:"developer",testerUid:"other",appId:pkg,status:"PASS"});
    });
    const firebase = require("firebase/compat/app");
    require("firebase/compat/firestore");
    const fresh = new Date();
    const expired = new Date(fresh.getTime()-91*86400000);
    const run = (at,id) => ({
      ownerUid:"developer",testerUid:"other",appId:pkg,runId:id,sessionStatus:"FINISHED",status:"PASS",
      startedAt:at,endedAt:at,stepResults:[],androidApi:34,appVersion:"1.0",scenarioName:"Smoke",elapsedSeconds:0
    });
    await check("SPARK-01 current report accepted and immutable retry allowed", async () => {
      const ref=other.doc("testRuns/current-spark-case");
      const value=run(fresh,"fresh");
      await assertSucceeds(ref.set(value));
      await assertSucceeds(ref.set(value));
    });
    await check("SPARK-02 expired report creation denied", () =>
      assertFails(other.doc("testRuns/expired-spark-case").set(run(expired,"expired"))));
    await check("SPARK-03 owner may page descending reports, stranger denied", async () => {
      const reports = db => db.collection("testRuns").where("ownerUid","==","developer")
        .where("appId","==",pkg).where("endedAt","<",new Date(Date.now()+86400000)).orderBy("endedAt","desc").limit(100);
      assert.equal((await assertSucceeds(reports(dev).get())).size,1);
      await assertFails(reports(stranger).get());
    });
    await env.withSecurityRulesDisabled(async context => {
      await context.firestore().doc("dailyReports/spark-fixture").set({ownerUid:"developer",appId:pkg,dayUtc:"2026-11-30",total:1});
      await context.firestore().doc("sparkMaintenanceDays/spark-fixture").set({caseCount:1});
    });
    await check("SPARK-04 daily summary owner only", async () => {
      const summaries = db => db.collection("dailyReports").where("ownerUid","==","developer")
        .where("appId","==",pkg).orderBy("dayUtc","desc").limit(30);
      assert.equal((await assertSucceeds(summaries(dev).get())).size,1);
      await assertFails(summaries(other).get());
      await assertFails(dev.doc("dailyReports/spark-fixture").update({total:999}));
    });
    await check("SPARK-05 retention marker admin-only", async () => {
      await assertFails(dev.doc("sparkMaintenanceDays/spark-fixture").get());
      await assertFails(dev.doc("sparkMaintenanceDays/fake").set({caseCount:0}));
    });
    const evidence = (reportId, changes={}) => ({
      reportId, appId:pkg, ownerUid:"developer", testerUid:"other", stepIndex:1,
      createdAt:firebase.firestore.FieldValue.serverTimestamp(), imageBase64:"/9j/2Q==", ...changes
    });
    const image = db => db.doc("runEvidence/failed-case");
    await check("EV-01 owner can read absent evidence for own report", async () => {
      assert.equal((await assertSucceeds(image(dev).get())).exists,false);
    });
    await check("EV-02 stranger cannot create evidence", () => assertFails(image(stranger).set(evidence("failed-case"))));
    await check("EV-03 pass cannot attach evidence", () => assertFails(other.doc("runEvidence/passed-case").set(evidence("passed-case"))));
    await check("EV-04 wrong recipient denied", () => assertFails(image(other).set(evidence("failed-case",{ownerUid:"stranger"}))));
    await check("EV-05 oversized image denied", () => assertFails(image(other).set(evidence("failed-case",{imageBase64:"A".repeat(280001)}))));
    await check("EV-06 tester attaches reviewed failed-case image", () => assertSucceeds(image(other).set(evidence("failed-case"))));
    await check("EV-07 developer reads own evidence", () => assertSucceeds(image(dev).get()));
    await check("EV-08 tester reads own evidence", () => assertSucceeds(image(other).get()));
    await check("EV-09 stranger cannot read evidence", () => assertFails(image(stranger).get()));
    await check("EV-10 guest cannot read evidence", () => assertFails(image(guest).get()));
    await check("EV-11 image immutable", () => assertFails(image(other).update({imageBase64:"different"})));
    await check("EV-12 owner-scoped cleanup query", async () => {
      assert.equal((await assertSucceeds(dev.collection("runEvidence").where("ownerUid","==","developer").get())).size,1);
    });
    await check("EV-13 stranger cannot delete evidence", () => assertFails(image(stranger).delete()));
    await check("EV-14 tester can remove shared image", () => assertSucceeds(image(other).delete()));
    const progress = db => db.doc("users/other/qaProgress/" + pkg);
    await check("PROGRESS-01 missing profile rejects write", () => assertFails(progress(other).set({days:["2026-11-27"]})));
    await check("PROGRESS-02 account can save own progress", async () => {
      await assertSucceeds(other.doc("users/other").set({displayName:"Tester"}));
      await assertSucceeds(progress(other).set({days:["2026-11-27","2026-11-28"]}));
    });
    await check("PROGRESS-03 same account can restore and merge", async () => {
      await assertSucceeds(other.runTransaction(async tx => {
        const previous = await tx.get(progress(other));
        tx.set(progress(other),{days:[...new Set([...previous.get("days"),"2026-11-29","2026-11-28"])]});
      }));
      assert.deepEqual((await assertSucceeds(progress(other).get())).get("days"),["2026-11-27","2026-11-28","2026-11-29"]);
    });
    await check("PROGRESS-04 developer cannot read private progress", () => assertFails(progress(dev).get()));
    await check("PROGRESS-05 guest cannot read private progress", () => assertFails(progress(guest).get()));
    await check("PROGRESS-06 other account cannot write private progress", () => assertFails(progress(stranger).set({days:[]})));
    await check("PROGRESS-07 extra fields rejected", () => assertFails(progress(other).set({days:[], screenshot:"secret"})));
    await check("PROGRESS-08 oversized date list rejected", () => assertFails(progress(other).set({days:Array(62).fill("2026-11-27")})));
    await check("PROGRESS-09 account can list own progress", async () => {
      assert.equal((await assertSucceeds(other.collection("users/other/qaProgress").get())).size,1);
      await assertFails(dev.collection("users/other/qaProgress").get());
    });
    await check("PROGRESS-10 profile deletion blocks recreation; owner can clean up", async () => {
      await assertSucceeds(other.doc("users/other").delete());
      await assertFails(progress(other).set({days:["2026-11-30"]}));
      await assertSucceeds(progress(other).delete());
    });
    // Match the actual Android discussion query and write payload.
    const photo = "https://lh3.googleusercontent.com/a/test";
    await assertSucceeds(other.doc("users/other").set({displayName:"Tester",photoUrl:photo},{merge:true}));
    await assertSucceeds(dev.doc("users/developer").set({displayName:"Developer",photoUrl:""},{merge:true}));
    const comment = (authorUid, authorName, changes={}) => ({
      appId:pkg, authorUid, authorName, photoUrl:authorUid==="other"?photo:"",
      body:"Testing feedback", replyTo:"", termsVersion:1,
      createdAt:firebase.firestore.FieldValue.serverTimestamp(), ...changes
    });
    const discussion = db => db.collection("appComments").where("appId","==",pkg)
      .orderBy("createdAt","desc").limit(100);
    await check("DISC-01 joined tester can read empty discussion", async () =>
      assert.equal((await assertSucceeds(discussion(other).get())).size,0));
    await check("DISC-02 joined tester can post after agreement", () =>
      assertSucceeds(other.doc("appComments/first").set(comment("other","Tester"))));
    await check("DISC-03 tester sees posted comment", async () =>
      assert.equal((await assertSucceeds(discussion(other).get())).size,1));
    await check("DISC-04 developer can read and reply", async () => {
      assert.equal((await assertSucceeds(discussion(dev).get())).size,1);
      await assertSucceeds(dev.doc("appComments/reply").set(comment("developer","Developer",{replyTo:"first"})));
    });
    await check("DISC-05 outsider and guest cannot list or post", async () => {
      await assertFails(discussion(stranger).get());
      await assertFails(discussion(guest).get());
      await assertFails(stranger.doc("appComments/outsider").set(comment("stranger","Tester")));
    });
    await check("DISC-06 joined tester cannot spoof identity or skip terms", async () => {
      await assertFails(other.doc("appComments/spoof").set(comment("developer","Developer")));
      await assertFails(other.doc("appComments/terms").set(comment("other","Tester",{termsVersion:0})));
    });
    await check("DISC-07 block list works for owner only", async () => {
      const path = "discussionBlocks/other/users/developer";
      await assertSucceeds(other.doc(path).set({createdAt:firebase.firestore.FieldValue.serverTimestamp()}));
      assert.equal((await assertSucceeds(other.collection("discussionBlocks/other/users").get())).size,1);
      await assertFails(dev.doc(path).get());
      await assertSucceeds(other.doc(path).delete());
    });
    await check("DISC-08 author cleanup and owner moderation", async () => {
      assert.equal((await assertSucceeds(other.collection("appComments").where("authorUid","==","other").get())).size,1);
      await assertFails(stranger.doc("appComments/first").delete());
      await assertSucceeds(dev.doc("appComments/first").delete());
      await assertSucceeds(dev.doc("appComments/reply").delete());
    });
    const adminEmail = "admin@example.test";
    const admin = env.authenticatedContext("support-admin", {
      email: adminEmail, email_verified: true, firebase: { sign_in_provider: "google.com" }
    }).firestore();
    const impostor = env.authenticatedContext("impostor", {
      email: adminEmail, email_verified: true, firebase: { sign_in_provider: "google.com" }
    }).firestore();
    await env.withSecurityRulesDisabled(async context => {
      await context.firestore().doc("supportConfig/admin").set({uid:"support-admin",email:adminEmail});
    });
    const writeSupport = (client, uid, authorUid, id, fromSupport, extra={}) => {
      const batch = client.batch();
      const thread = client.doc("supportThreads/"+uid);
      const now = firebase.firestore.FieldValue.serverTimestamp();
      batch.set(thread, {ownerUid:uid, ...(fromSupport?{}:{ownerName:"Tester"}),
        updatedAt:now,lastFromSupport:fromSupport,lastMessageId:id}, {merge:true});
      batch.set(thread.collection("messages").doc(id), {authorUid,fromSupport,body:"Support test",createdAt:now,...extra});
      return batch.commit();
    };
    await check("SUP-01 private user creates thread and message atomically", () =>
      assertSucceeds(writeSupport(other,"other","other","m1",false)));
    await check("SUP-02 own thread and message query", () =>
      assertSucceeds(other.collection("supportThreads/other/messages").orderBy("createdAt").limitToLast(100).get()));
    await check("SUP-03 stranger and guest cannot read or reply", async () => {
      await assertFails(stranger.doc("supportThreads/other").get());
      await assertFails(stranger.collection("supportThreads/other/messages").get());
      await assertFails(guest.collection("supportThreads/other/messages").get());
      await assertFails(writeSupport(stranger,"other","stranger","m2",false));
    });
    await check("SUP-04 admin lists inbox and replies", async () => {
      assert.equal((await assertSucceeds(admin.collection("supportThreads").orderBy("updatedAt","desc").get())).size,1);
      await assertSucceeds(writeSupport(admin,"other","support-admin","m2",true));
    });
    await check("SUP-05 verified email alone cannot impersonate configured admin", async () => {
      await assertFails(impostor.doc("supportConfig/admin").get());
      await assertFails(impostor.collection("supportThreads").get());
      await assertFails(writeSupport(other,"other","other","fake",true));
    });
    await check("SUP-06 user cannot change administrator configuration or device tokens", async () => {
      await assertFails(other.doc("supportConfig/admin").set({uid:"other",email:"other@example.test"}));
      await assertFails(other.doc("supportConfig/admin/devices/test").set({uid:"other",token:"fake",updatedAt:firebase.firestore.FieldValue.serverTimestamp()}));
      await assertSucceeds(admin.doc("supportConfig/admin/devices/test").set({uid:"support-admin",token:"fake",updatedAt:firebase.firestore.FieldValue.serverTimestamp()}));
    });
    await check("SUP-07 invalid and standalone message denied", async () => {
      await assertFails(writeSupport(other,"other","other","large",false,{body:"A".repeat(2001)}));
      await assertFails(other.doc("supportThreads/other/messages/standalone").set({authorUid:"other",fromSupport:false,body:"test",createdAt:firebase.firestore.FieldValue.serverTimestamp()}));
    });
    await check("SUP-08 account cleanup deletes own conversation", async () => {
      await assertSucceeds(other.doc("supportThreads/other/messages/m1").delete());
      await assertSucceeds(other.doc("supportThreads/other/messages/m2").delete());
      await assertSucceeds(other.doc("supportThreads/other").delete());
    });
    await check("TPL-01 archive requires owner and prior unpublish", async () => {
      await assertSucceeds(dev.doc(path).update({status:"published",updatedAt:new Date()}));
      await assertFails(dev.doc(path).update({status:"archived",updatedAt:new Date()}));
      await assertSucceeds(dev.doc(path).update({status:"draft",updatedAt:new Date()}));
      await assertFails(other.doc(path).update({status:"archived",updatedAt:new Date()}));
      await assertSucceeds(dev.doc(path).update({status:"archived",updatedAt:new Date()}));
    });
    await check("TPL-02 archived listing stays private and preserves versions and reports", async () => {
      const archived = await assertSucceeds(dev.doc(path).get());
      assert.equal(archived.get("status"),"archived");
      assert.equal(archived.get("scenarioVersion"),2);
      await assertFails(other.doc(path).get());
      await assertFails(guest.doc(path).get());
      await assertSucceeds(dev.doc(path + "/scenarioVersions/v000002").get());
      await assertSucceeds(dev.doc("testRuns/current-spark-case").get());
    });
    await check("TPL-03 owner can publish again without resetting version history", async () => {
      await assertSucceeds(dev.runTransaction(async tx => {
        const prior = await tx.get(dev.doc(path));
        assert.equal(prior.get("scenarioVersion"),2);
        tx.update(dev.doc(path),{status:"published",scenarioVersion:3,updatedAt:new Date()});
        tx.set(dev.doc(path + "/scenarioVersions/v000003"),snapshot(3));
      }));
      await assertSucceeds(dev.doc(path + "/scenarioVersions/v000002").get());
      await assertSucceeds(guest.doc(path).get());
    });
    console.log("RESULT: " + count + "/" + count + " PASSED");
  } finally { await env.cleanup(); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
