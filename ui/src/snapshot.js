const STATES = new Set(['AVAILABLE', 'STALE', 'UNAVAILABLE', 'ERROR']);
const SCOPES = new Set(['HOST', 'CONTAINER', 'PROCESS', 'UNKNOWN']);
export function snapshotFromSamples(groups, now = Date.now(), ai = {}) {
  const metrics = [];
  for (const [id, input] of Object.entries(groups).slice(0, 256)) {
    if (!Array.isArray(input)) continue;
    const history = input.slice(-120).filter(s => s?.id === id && Number.isFinite(Date.parse(s.observedAt))
      && Date.parse(s.observedAt) <= now + 5000 && STATES.has(s.state) && SCOPES.has(s.scope)
      && (s.value == null || Number.isFinite(s.value)))
      .map(s=>({...s,value:['AVAILABLE','STALE'].includes(s.state)?s.value??null:null,
        state:s.state==='AVAILABLE'&&!Number.isFinite(s.value)?'UNAVAILABLE':s.state}))
      .sort((a,b) => Date.parse(a.observedAt)-Date.parse(b.observedAt));
    const latest = history.at(-1);
    if (!latest) continue;
    const state = latest.state === 'AVAILABLE' && now-Date.parse(latest.observedAt)>15000 ? 'STALE' : latest.state;
    metrics.push({id,label:latest.label,unit:latest.unit,value:latest.value,state,scope:latest.scope,
      observedAt:latest.observedAt,source:latest.source??null,reason:latest.reason??null,history});
  }
  const times = metrics.map(m=>Date.parse(m.observedAt));
  const scopes = new Set(metrics.map(m=>m.scope));
  return {status:'ready',updatedAt:times.length?new Date(Math.max(...times)).toISOString():null,
    scope:scopes.size===1?[...scopes][0]:'UNKNOWN',metrics,
    ai:{model:null,configuredContext:null,loadedContext:null,occupiedContext:null,inputTokensPerSecond:null,outputTokensPerSecond:null,...ai}};
}


/** Merge new observations into a tab-local ring; historical reads are explicit.
 * Equal timestamps replace earlier versions instead of multiplying readings. */
export function mergeSampleGroups(previous, incoming) {
  const groups = {};
  const keys = [...new Set([...Object.keys(previous??{}), ...Object.keys(incoming??{})])]
    .filter(id=>/^[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+$/.test(id)).slice(0,256);
  for (const id of keys) {
    const combined = [...(Array.isArray(previous?.[id])?previous[id]:[]), ...(Array.isArray(incoming?.[id])?incoming[id]:[])];
    const unique = new Map();
    for (const sample of combined) if (sample?.id === id && Number.isFinite(Date.parse(sample.observedAt))) unique.set(sample.observedAt,sample);
    groups[id] = [...unique.values()].sort((a,b)=>Date.parse(a.observedAt)-Date.parse(b.observedAt)).slice(-120);
  }
  return groups;
}
