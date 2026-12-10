// Browser-local convenience only. The server still validates every submitted value.
const safeString = value => typeof value === 'string' && value.length <= 1024 && !/[\x00-\x1f\x7f]/.test(value);
const sensitive = p => p.type === 'SECRET_REFERENCE' || /password|secret|credential|token(?!s)/i.test(p.name);
export function browserStorage(){try{return window.localStorage;}catch{return null;}}
export const valuesKey = user => `linux-utils.action-values.v1.${encodeURIComponent(user || 'anonymous')}`;
export function readValues(storage, user) {
  try { const raw=storage.getItem(valuesKey(user)); if(!raw||raw.length>131072)return {}; const data=JSON.parse(raw); return data&&typeof data==='object'&&!Array.isArray(data)?data:{}; } catch { return {}; }
}
function permitted(p,value) {
  if(!safeString(value)||value==='')return false;
  if(p.type==='ENUM')return p.choices?.includes(value);
  if(p.type==='INTEGER')return /^[0-9]+$/.test(value)&&Number.isSafeInteger(Number(value))&&(p.minimum==null||Number(value)>=p.minimum)&&(p.maximum==null||Number(value)<=p.maximum);
  if(p.type==='PATH')return value.startsWith('/');
  if(p.type==='BOOLEAN')return ['true','false'].includes(value);
  if(p.pattern)try{return new RegExp(`^(?:${p.pattern})$`).test(value);}catch{return false;}
  return true;
}
export function fieldSuggestions(parameter,ai={}) {
  const values=[...(parameter.suggestions??[])];
  if(parameter.name==='input.model'){if(ai.model)values.unshift(ai.model);values.push(...(ai.models??[]).map(m=>m.model));}
  if(parameter.name==='input.context'&&Number.isFinite(ai.configuredContext))values.unshift(String(ai.configuredContext));
  return [...new Set(values.filter(v=>permitted(parameter,v)))].slice(0,32);
}
export function initialValues(operation, remembered={}, ai={}) {
  const previous=remembered[operation.id]??{};
  return Object.fromEntries((operation.parameters??[]).map(p=>{
    let value=p.defaultValue??(p.type==='ENUM'?p.choices?.[0]:p.type==='BOOLEAN'?'false':'')??'';
    if(p.name==='input.model'&&ai.model)value=ai.model;
    if(p.name==='input.context'&&Number.isFinite(ai.configuredContext))value=String(ai.configuredContext);
    if(p.name==='input.cache'&&ai.cacheType)value=ai.cacheType;
    if(p.name==='input.budget'&&Number.isFinite(ai.ramLimitBytes))value=String(Math.round(ai.ramLimitBytes/1073741824));
    if(p.name==='input.cpus'&&Number.isInteger(ai.cpuLimit))value=String(ai.cpuLimit);
    if(ai.memoryLimits){const key={'input.target':'targetGiB','input.sustained':'stopGiB','input.critical':'criticalGiB'}[p.name];if(key&&Number.isFinite(ai.memoryLimits[key]))value=String(ai.memoryLimits[key]);}
    if(!sensitive(p)&&permitted(p,previous[p.name]))value=previous[p.name];
    if(value&&!permitted(p,value))value=p.defaultValue??'';
    return [p.name,value];
  }));
}
export function rememberValues(storage,user,operation,values) {
  const all=readValues(storage,user), saved={};
  for(const p of operation.parameters??[])if(!sensitive(p)&&permitted(p,values[p.name]))saved[p.name]=values[p.name];
  delete all[operation.id];all[operation.id]=saved;
  const entries=Object.entries(all).slice(-100);
  while(entries.length>1&&JSON.stringify(Object.fromEntries(entries)).length>131072)entries.shift();
  const bounded=Object.fromEntries(entries);
  try{storage.setItem(valuesKey(user),JSON.stringify(bounded));}catch{/* Storage disabled/full: execution still works. */}
  return bounded;
}
export function readyToRun(operation,values){return (operation.parameters??[]).every(p=>!p.required&&!values[p.name]||permitted(p,values[p.name]));}
// Read-only operations keep server plans, CSRF, ownership and script revalidation;
// only the redundant second user click is removed. Never auto-execute mutations.
export async function executeReadOnly(operation,values,onPlan,onExecute){
  if(operation.mode!=='READ_ONLY'||operation.available===false)throw Error('Read-only operation required');
  const plan=await onPlan(operation.id,values);
  if(!plan?.id||plan.operationId!==operation.id||plan.mode!=='READ_ONLY'||!Number.isFinite(Date.parse(plan.expiresAt))||Date.parse(plan.expiresAt)<=Date.now())throw Error('Invalid read-only execution plan');
  return onExecute(plan.id);
}
