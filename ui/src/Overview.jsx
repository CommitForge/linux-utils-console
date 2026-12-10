import React, {useMemo, useState} from 'react';
import {
  normalizeSnapshot, selectModeMetrics, metricViewModel, formatMetricValue, MODE_LABELS,
  DEFAULT_SUMMARY_WINDOW_MS, CHART_WIDTH, CHART_HEIGHT, CHART_INSET,
  METRIC_GROUPS, metricGroup, metricDevice, metricDeviceLabel, isTransferCounter, cumulativeCounter,
} from './chartModel.js';
import './Overview.css';

const STATE_CLASS={AVAILABLE:'is-live',STALE:'is-stale',UNAVAILABLE:'is-muted',ERROR:'is-error'};
const STATE_TEXT={AVAILABLE:'Live',STALE:'Stale',UNAVAILABLE:'Unavailable',ERROR:'Error'};
const fmtValue = formatMetricValue;
function fmtTime(iso){
  const t=Number.isFinite(Date.parse(iso))?Date.parse(iso):null;
  return t===null?'No observation':new Date(t).toLocaleTimeString();
}
function age(iso,now){
  const time=Date.parse(iso);
  if(!Number.isFinite(time))return 'No observation';
  const seconds=Math.max(0,Math.floor((now-time)/1000));
  return seconds<5?'Just now':seconds<60?`${seconds}s ago`:`${Math.floor(seconds/60)}m ago`;
}
function fmtNumber(number){return Number.isFinite(number)?number.toLocaleString(undefined,{maximumFractionDigits:2}):'Unavailable';}

/** SVG series preserves missing observations as gaps and real elapsed time. */
export function SeriesChart({vm}){
  const segments=vm.segments,ticks=vm.axis.ticks.slice(0,3);
  const W=CHART_WIDTH,H=CHART_HEIGHT,I=CHART_INSET;
  const pathFor=pts=>pts.map((p,i)=>`${i===0?'M':'L'}${p.x.toFixed(2)},${p.y.toFixed(2)}`).join(' ');
  return <div className="series-wrap"><svg className="chart" viewBox={`0 0 ${W} ${H}`} role="img"
    aria-label={`${vm.metric.label} time series`} preserveAspectRatio="none">
    {[.25,.5,.75].map(y=><line key={y} className="chart-grid" x1={I} y1={H*y} x2={W-I} y2={H*y}/>)}
    {segments.length===0&&<text className="chart-empty" x={W/2} y={H/2} textAnchor="middle">Waiting for measurements</text>}
    {segments.map((seg,i)=>seg.length===1?<circle key={i} className="chart-dot" cx={seg[0].x} cy={seg[0].y} r={3}/>
      :<path key={i} className="chart-line" d={pathFor(seg)} fill="none"/>)}
  </svg><div className="chart-labels">{ticks.map((t,i)=><time key={i} dateTime={new Date(t).toISOString()}>{new Date(t).toLocaleTimeString()}</time>)}</div></div>;
}

export function MetricCard({metric,now=Date.now(),summaryWindowMs=null,cumulative=false}){
  const transfer=useMemo(()=>cumulative?cumulativeCounter(metric):null,[metric,cumulative]);
  const display=transfer?{...metric,label:metric.label.replace(/ total$/i,''),value:transfer.total,
    state:metric.state==='AVAILABLE'&&transfer.total===null?'UNAVAILABLE':metric.state,history:transfer.history}:metric;
  const vm=useMemo(()=>metricViewModel(display,{summaryWindowMs,now}),[metric,transfer,summaryWindowMs,now]);
  const state=STATE_CLASS[display.state]??'is-muted',summary=vm.summary;
  return <article className={`metric-card ${state}`} aria-label={display.label}>
    <header className="metric-head"><h3>{display.label}</h3><span className={`badge ${state}`}>{STATE_TEXT[display.state]??display.state}</span></header>
    <div className="metric-reading"><strong>{fmtValue(display.value,display.unit)}</strong>{display.unit==='PERCENT'&&Number.isFinite(display.value)&&<meter min="0" max="100" value={Math.max(0,Math.min(100,display.value))} aria-label={`${display.label} percent`}/>}</div>
    <p className="metric-caption">{transfer?`Observed transfer · ${(transfer.coveredMs/1000).toLocaleString()}s covered`:age(display.observedAt,now)}</p>
    <SeriesChart vm={vm}/>
    {summary&&<dl className="card-summary"><div><dt>Min</dt><dd>{fmtValue(summary.min,display.unit)}</dd></div><div><dt>Peak</dt><dd>{fmtValue(summary.max,display.unit)}</dd></div><div><dt>Mean</dt><dd>{fmtValue(summary.mean,display.unit)}</dd></div></dl>}
    <details className="measurement-info"><summary aria-label={`Measurement details for ${display.label}`}>ⓘ Measurement</summary><dl><div><dt>Scope</dt><dd>{metric.scope.toLowerCase()}</dd></div><div><dt>Source</dt><dd>{metric.source||'Not reported'}</dd></div><div><dt>Observed</dt><dd>{fmtTime(metric.observedAt)}</dd></div>{metric.reason&&<div><dt>Status</dt><dd>{metric.reason}</dd></div>}<div><dt>Metric</dt><dd>{metric.id}</dd></div></dl>{transfer&&<p>Measured counter increments in this loaded window. Resets, missing observations and gaps over 15 seconds are excluded.</p>}</details>
  </article>;
}

function MetricSection({group,now,summaries}){
  const [selected,setSelected]=useState('all');
  const devices=[...new Set(group.metrics.map(metricDevice).filter(Boolean))];
  const effective=devices.includes(selected)?selected:'all';
  const shown=effective==='all'?group.metrics:group.metrics.filter(m=>metricDevice(m)===effective);
  return <section className={`metric-section group-${group.id}`} aria-label={group.title}><div className="metric-section-heading"><h2><span aria-hidden="true">{group.icon}</span>{group.title}<small>{shown.length}</small></h2>{devices.length>1&&<select aria-label={`${group.title} device`} value={effective} onChange={event=>setSelected(event.target.value)}><option value="all">All devices</option>{devices.map(device=><option key={device} value={device}>{metricDeviceLabel(group.metrics,device)}</option>)}</select>}</div><div className="metric-grid">{shown.map(metric=><MetricCard key={metric.id} metric={metric} now={now} summaryWindowMs={summaries?DEFAULT_SUMMARY_WINDOW_MS:null}/>)}</div></section>;
}

function AiFacts({ai,now}){
  const facts=[['Configured context',ai.configuredContext,'tokens'],['Loaded context',ai.loadedContext,'tokens'],['Occupied context',ai.occupiedContext,'tokens']];
  return <section className="ai-console" aria-label="AI inference monitor"><header><div className="ai-model-icon" aria-hidden="true">✦</div><div className="ai-model"><span className="eyebrow">Inference engine</span><h2>{ai.model||'No model reported'}</h2><p>{[ai.runtime,ai.version,ai.residency].filter(Boolean).join(' · ')||'Waiting for runtime observations'}</p></div><span className={`badge ${STATE_CLASS[ai.state]||'is-muted'}`}>{STATE_TEXT[ai.state]||'Not reported'}</span></header>
    <div className="ai-throughput"><div><span>↗ Output speed</span><strong>{fmtNumber(ai.outputTokensPerSecond)}<small>{Number.isFinite(ai.outputTokensPerSecond)?' tokens/s':''}</small></strong></div><div><span>↙ Prompt processing</span><strong>{fmtNumber(ai.inputTokensPerSecond)}<small>{Number.isFinite(ai.inputTokensPerSecond)?' tokens/s':''}</small></strong></div><p>{ai.throughputObservedAt?`Latest completed request · ${age(ai.throughputObservedAt,now)}`:'No completed-request timing reported'}</p></div>
    <div className="ai-context">{facts.map(([label,value,unit])=><div key={label}><span>{label}</span><strong>{fmtNumber(value)}</strong><small>{Number.isFinite(value)?unit:''}</small></div>)}</div>
    {Number.isFinite(ai.occupiedContext)&&ai.loadedContext>0&&<div className="context-capacity"><meter min="0" max={ai.loadedContext} value={Math.min(ai.occupiedContext,ai.loadedContext)} aria-label="Loaded context occupied"/><span>{(100*ai.occupiedContext/ai.loadedContext).toFixed(1)}% of loaded context</span></div>}
    <details className="measurement-info"><summary>ⓘ Runtime & request details</summary><dl>{[['Source',ai.source],['Status',ai.reason],['Model quantization',ai.quantization],['KV cache',ai.cacheType],['Flash attention',typeof ai.flashAttention==='boolean'?(ai.flashAttention?'Enabled':'Disabled'):null],['Model allocation',Number.isFinite(ai.modelBytes)?fmtValue(ai.modelBytes,'BYTES'):null],['GPU allocation',Number.isFinite(ai.vramBytes)?fmtValue(ai.vramBytes,'BYTES'):null],['Prompt tokens',Number.isFinite(ai.inputTokens)?fmtNumber(ai.inputTokens):null],['Generated tokens',Number.isFinite(ai.outputTokens)?fmtNumber(ai.outputTokens):null],['Container RAM limit',Number.isFinite(ai.ramLimitBytes)?fmtValue(ai.ramLimitBytes,'BYTES'):null],['Container CPU limit',Number.isFinite(ai.cpuLimit)?fmtNumber(ai.cpuLimit):null],['GPU free target',ai.memoryLimits?`${ai.memoryLimits.targetGiB} GiB`:null],['GPU free stop',ai.memoryLimits?`${ai.memoryLimits.stopGiB} GiB`:null],['GPU free critical',ai.memoryLimits?`${ai.memoryLimits.criticalGiB} GiB`:null],['Prompt duration',Number.isFinite(ai.promptMillis)?fmtValue(ai.promptMillis,'MILLISECONDS'):null],['Generation duration',Number.isFinite(ai.generationMillis)?fmtValue(ai.generationMillis,'MILLISECONDS'):null]].map(([label,value])=><div key={label}><dt>{label}</dt><dd>{value??'Not reported'}</dd></div>)}</dl><p>Configured context is the requested limit. Loaded context is the model allocation. Occupied context requires a live inference-slot measurement; request token counts alone do not measure it. Speeds describe the latest completed request, rather than a live token counter.</p></details>
    <details className="measurement-info installed-models"><summary>▤ Installed models ({ai.models?.length??0})</summary>{ai.models?.length?<ul>{ai.models.map(model=><li key={model.model}><span>{model.model}{model.model===ai.model&&<small> Current</small>}</span><strong>{Number.isFinite(model.sizeBytes)?fmtValue(model.sizeBytes,'BYTES'):'Size not reported'}</strong></li>)}</ul>:<p>No installed-model inventory reported.</p>}</details>
  </section>;
}

export default function Overview({snapshot,mode='system',onModeChange,onLoadHistory,historyLoading=false,historyLoaded=false,historyError=''}){
  const view=useMemo(()=>normalizeSnapshot(snapshot),[snapshot]),now=Date.now();
  const [summaries,setSummaries]=useState(false),[cumulative,setCumulative]=useState(false);
  const visible=useMemo(()=>selectModeMetrics(view.metrics,mode),[view,mode]);
  const current=visible.filter(m=>!isTransferCounter(m)),counters=visible.filter(isTransferCounter);
  const groups=Object.entries(METRIC_GROUPS).map(([id,group])=>({...group,id,metrics:current.filter(m=>metricGroup(m)===id)})).filter(g=>g.metrics.length);
  const live=visible.filter(m=>m.state==='AVAILABLE').length;
  return <section className="overview" aria-label="Monitoring overview"><div className="overview-heading"><div><span className="eyebrow">Live workspace</span><h1>{MODE_LABELS[mode]||'System'} monitor</h1></div><p className="overview-meta"><span className={`status-dot ${view.status==='ready'?'is-live':''}`}/>{view.status==='error'?'Connection interrupted':view.status==='loading'?'Connecting':`${live} measured signals`}<small>Updated {fmtTime(view.updatedAt)}</small></p></div>
    <div className="overview-bar"><div className="modes" role="group" aria-label="Monitoring mode">{Object.entries(MODE_LABELS).map(([key,label])=><button key={key} type="button" className={`mode ${mode===key?'is-active':''}`} aria-pressed={mode===key} onClick={()=>onModeChange?.(key)}><span aria-hidden="true">{key==='system'?'◉':key==='ai'?'✦':'◈'}</span> {label}</button>)}</div><div className="monitor-options"><button className="history-load" type="button" disabled={historyLoading} onClick={onLoadHistory}>{historyLoading?'Loading…':historyLoaded?'↺ Retained history':'◷ Load retained history'}</button><label><input type="checkbox" checked={summaries} onChange={event=>setSummaries(event.target.checked)}/> 1m statistics</label><label><input type="checkbox" checked={cumulative} onChange={event=>setCumulative(event.target.checked)}/> Cumulative transfers</label><details className="monitor-help"><summary aria-label="About monitoring">ⓘ</summary><p>Views share the same hardware readings and do not start or stop services. Charts grow from current observations in this tab. Load retained history only when wanted; gaps stay missing. Statistics use the last minute of loaded measurements. Cumulative transfers are calculated only when requested, using measured byte counters. Runtime/process scope is identified in each card.</p></details></div></div>
    {historyError&&<p className="notice" role="status">{historyError}</p>}
    {mode==='ai'&&<AiFacts ai={view.ai} now={now}/>}
    {mode==='gaming'&&<div className="mode-caption"><span aria-hidden="true">◈</span> Gaming comparison uses the same system and graphics measurements.{!visible.some(m=>m.unit==='FRAMES_PER_SECOND')&&<span>No FPS collector is connected.</span>}</div>}
    {view.status==='error'&&<p className="notice" role="alert">Measurements unavailable. Retrying…</p>}
    {groups.map(group=><MetricSection key={group.id} group={group} now={now} summaries={summaries}/>)}
    {cumulative&&<section className="metric-section" aria-label="Cumulative transfers"><h2><span aria-hidden="true">∑</span>Observed transfers<small>Loaded window</small></h2>{counters.length?<div className="metric-grid">{counters.map(metric=><MetricCard key={metric.id} metric={metric} now={now} cumulative/>)}</div>:<p className="notice">No network or disk byte counters reported.</p>}</section>}
    {current.length===0&&<p className="notice">{view.status==='loading'?'Loading monitoring components…':'No hardware measurements reported.'}</p>}
  </section>;
}
