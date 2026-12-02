"use strict";
function dayWindow(day) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(day)) throw Error("Invalid UTC day");
  const start = new Date(day+"T00:00:00.000Z");
  if (!Number.isFinite(+start) || start.toISOString().slice(0,10)!==day) throw Error("Invalid UTC day");
  return {start,end:new Date(+start+86400000)};
}

function utcDay(now,daysBack=0) {
  const day=new Date(Date.UTC(now.getUTCFullYear(),now.getUTCMonth(),now.getUTCDate()-daysBack));
  return day.toISOString().slice(0,10);
}

function summarize(rows,day) {
  const groups=new Map();
  for (const r of rows) {
    if (typeof r.ownerUid!=="string" || !r.ownerUid || typeof r.appId!=="string" || !r.appId) throw Error("Malformed report; no retention performed");
    const id=r.ownerUid+"_"+r.appId+"_"+day;
    if(!groups.has(id)) groups.set(id,{id,ownerUid:r.ownerUid,appId:r.appId,dayUtc:day,total:0,pass:0,fail:0,stopped:0,incomplete:0,testers:new Set(),devices:new Set(),sessions:new Set(),communityTotal:0,communityPass:0,communityFail:0});
    const g=groups.get(id);
    if(g.ownerUid!==r.ownerUid || g.appId!==r.appId) throw Error("Digest ID collision");
    g.total++;
    if(r.status==="PASS")g.pass++;else if(r.status==="FAIL")g.fail++;else if(r.status==="STOPPED")g.stopped++;else g.incomplete++;
    if(r.testerUid)g.testers.add(r.testerUid);
    g.devices.add(JSON.stringify([r.deviceManufacturer||"",r.deviceModel||"",r.androidApi||0]));
    if(r.testerUid&&r.runId)g.sessions.add(JSON.stringify([r.testerUid,r.runId]));
    if(r.testerUid&&r.testerUid!==r.ownerUid){g.communityTotal++;if(r.status==="PASS")g.communityPass++;if(r.status==="FAIL")g.communityFail++;}
  }
  return [...groups.values()].map(({testers,devices,sessions,...g})=>({...g,uniqueTesters:testers.size,uniqueDevices:devices.size,uniqueSessions:sessions.size}));
}

function parseOptions(args) {
  const options={apply:false,project:"",confirmProject:"",maxReads:5000,maxWrites:400,maxDeletes:1000,day:""};
  const keys={"--project":"project","--confirm-project":"confirmProject","--max-reads":"maxReads","--max-writes":"maxWrites","--max-deletes":"maxDeletes","--day":"day"};
  for(const a of args) {
    if(a==="--apply"){options.apply=true;continue;}
    if(a==="--dry-run"){options.apply=false;continue;}
    const i=a.indexOf("=");
    const k=keys[a.slice(0,i)];
    if(i<0||!k)throw Error("Unknown option: "+a);
    const raw=a.slice(i+1);
    if(k.startsWith("max")){if(!/^\d+$/.test(raw)||+raw<1||+raw>20000)throw Error("Invalid budget: "+a);options[k]=+raw;}
    else options[k]=raw;
  }
  if(!/^[a-z][a-z0-9-]{4,28}[a-z0-9]$/.test(options.project))throw Error("Explicit --project=PROJECT_ID required");
  if(options.apply&&options.confirmProject!==options.project)throw Error("Apply requires matching --confirm-project");
  if(options.day)dayWindow(options.day);
  return options;
}

function retentionEligible(day,cutoffDay){return dayWindow(day).end<=dayWindow(cutoffDay).start;}

function plannedDeleteCount(reports,evidence){return reports*2+evidence;}
module.exports={dayWindow,utcDay,summarize,parseOptions,retentionEligible,plannedDeleteCount};
