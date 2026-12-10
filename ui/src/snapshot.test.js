import {test} from 'node:test';
import assert from 'node:assert/strict';
import {snapshotFromSamples,mergeSampleGroups} from './snapshot.js';
const now=Date.parse('2026-01-01T00:00:20Z');
const s={id:'runtime.cpu.load',label:'CPU',unit:'PERCENT',scope:'UNKNOWN',state:'AVAILABLE',value:0,observedAt:'2026-01-01T00:00:19Z'};
test('measured zero stays zero and unavailable AI is not invented',()=>{const v=snapshotFromSamples({[s.id]:[s]},now);assert.equal(v.metrics[0].value,0);assert.equal(v.metrics[0].state,'AVAILABLE');assert.equal(v.ai.outputTokensPerSecond,null);});
test('old, invalid and future readings cannot look live',()=>{assert.equal(snapshotFromSamples({[s.id]:[{...s,observedAt:'2026-01-01T00:00:00Z'}]},now).metrics[0].state,'STALE');for(const patch of [{value:NaN},{scope:'FAKE'},{observedAt:'2026-01-02T00:00:00Z'},{id:'other.id'}])assert.equal(snapshotFromSamples({[s.id]:[{...s,...patch}]},now).metrics.length,0);});
test('sort observations and bound retained data',()=>{const old={...s,observedAt:'2026-01-01T00:00:18Z',value:30};const v=snapshotFromSamples({[s.id]:[s,old]},now);assert.equal(v.metrics[0].value,0);assert.equal(v.metrics[0].history[0].value,30);assert.equal(snapshotFromSamples({[s.id]:Array(200).fill(s)},now).metrics[0].history.length,120);});

test('omitted null JSON values remain gaps rather than disappearing from history',()=>{
 const missing={...s,state:'UNAVAILABLE',observedAt:'2026-01-01T00:00:18Z'};delete missing.value;
 const result=snapshotFromSamples({[s.id]:[missing,s]},now);
 assert.equal(result.metrics[0].history.length,2);assert.equal(result.metrics[0].history[0].value,null);
 const invalid={...missing,state:'AVAILABLE'};
 assert.equal(snapshotFromSamples({[s.id]:[invalid]},now).metrics[0].state,'UNAVAILABLE');
});


test('AI provider metadata and measurement sources survive sample adaptation',()=>{
 const reading={...s,source:'Operating system counter',reason:'Collector report'};
 const result=snapshotFromSamples({[s.id]:[reading]},now,{model:'generic-model',configuredContext:131072,outputTokensPerSecond:41.2,source:'Completed request'});
 assert.equal(result.ai.model,'generic-model');assert.equal(result.ai.outputTokensPerSecond,41.2);
 assert.equal(result.metrics[0].source,'Operating system counter');assert.equal(result.metrics[0].reason,'Collector report');
});

test('bulk snapshots merge into a bounded tab-local ring without repeat samples',()=>{
 const old={...s,observedAt:'2026-01-01T00:00:18Z',value:1};
 const merged=mergeSampleGroups({[s.id]:[old,s]},{[s.id]:[{...s,value:2}]});
 assert.equal(merged[s.id].length,2);assert.equal(merged[s.id][1].value,2);
 const samples=Array.from({length:200},(_,i)=>({...s,observedAt:new Date(now-i*1000).toISOString()}));
 assert.equal(mergeSampleGroups({}, {[s.id]:samples})[s.id].length,120);
 assert.equal(mergeSampleGroups({}, {[s.id]:[{...s,id:'wrong.id'}]})[s.id].length,0);
});
