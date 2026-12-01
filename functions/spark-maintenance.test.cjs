"use strict";
const test=require("node:test");
const assert=require("node:assert/strict");
const {dayWindow,utcDay,summarize,parseOptions,retentionEligible,plannedDeleteCount}=require("./spark-retention.cjs");

test("UTC windows, exact 90-day boundary and invalid dates",()=>{
  assert.equal(utcDay(new Date("2026-12-01T12:00Z"),90),"2026-09-02");
  assert.equal(dayWindow("2026-11-30").end.toISOString(),"2026-12-01T00:00:00.000Z");
  assert.throws(()=>dayWindow("2026-02-30"));
  assert.equal(retentionEligible("2026-09-01","2026-09-02"),true);
  assert.equal(retentionEligible("2026-09-02","2026-09-02"),false);
});
test("dry-run default, explicit project guard and budget validation",()=>{
  assert.equal(parseOptions(["--project=sequmio-demo"]).apply,false);
  assert.throws(()=>parseOptions(["--apply","--project=sequmio-demo"]));
  assert.throws(()=>parseOptions(["--apply","--project=sequmio-demo","--confirm-project=other-demo"]));
  assert.equal(parseOptions(["--apply","--project=sequmio-demo","--confirm-project=sequmio-demo"]).apply,true);
  assert.throws(()=>parseOptions(["--project=sequmio-demo","--max-reads=0"]));
  assert.equal(plannedDeleteCount(3,4),10);
});
test("aggregate preserves case counts and distinct sessions; no tester identifiers persisted",()=>{
  const rows=[{ownerUid:"owner",appId:"app",testerUid:"tester",runId:"one",status:"PASS"},
    {ownerUid:"owner",appId:"app",testerUid:"tester",runId:"one",status:"FAIL"},
    {ownerUid:"owner",appId:"app",testerUid:"owner",runId:"one",status:"STOPPED"}];
  const [d]=summarize(rows,"2026-11-30");
  assert.equal(d.total,3);assert.equal(d.pass,1);assert.equal(d.fail,1);
  assert.equal(d.uniqueSessions,2);assert.equal(d.uniqueTesters,2);
  assert.equal(d.communityTotal,2);assert.equal(d.communityPass,1);
  assert.equal(d.communityFail,1);assert.equal(d.stopped,1);
  assert.equal(Object.hasOwn(d,"testers"),false);assert.equal(Object.hasOwn(d,"sessions"),false);
  assert.throws(()=>summarize([{appId:"x"}],"2026-11-30"));
});
