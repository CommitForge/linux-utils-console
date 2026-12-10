import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import './OperationsPanel.css';
import {interactiveCommand} from './operationTerminal.js';
import {browserStorage,readValues,initialValues,rememberValues,valuesKey,fieldSuggestions,readyToRun,executeReadOnly} from './actionValues.js';

/**
 * Fixed action catalog: single-click reads and explicit confirmation for changes.
 *
 * Boundary rules kept here rather than assumed:
 *  - every submitted value is a string (booleans as 'true'/'false');
 *  - a plan is required before Run, and any field/selection change drops it;
 *  - expired or unusable plans disable Run and say why;
 *  - job state is only ever what onJob reports; success is never inferred;
 *  - last used non-secret values stay in this browser, scoped to the signed-in user.
 */
const POLL_MS = 2000;
const ACTIVE_JOB_STATES = new Set(['QUEUED', 'RUNNING']);
const TERMINAL_JOB_STATES = new Set(['SUCCEEDED', 'FAILED', 'TIMED_OUT', 'OUTPUT_LIMIT', 'CANCELLED']);
const JOB_STATE_TEXT = {
  QUEUED: 'Queued', RUNNING: 'Running', SUCCEEDED: 'Succeeded',
  FAILED: 'Failed', TIMED_OUT: 'Timed out', OUTPUT_LIMIT: 'Output limit', CANCELLED:'Cancelled',
};
const JOB_STATE_CLASS = {
  QUEUED: 'is-queued', RUNNING: 'is-running', SUCCEEDED: 'is-live',
  FAILED: 'is-error', TIMED_OUT: 'is-stale', OUTPUT_LIMIT: 'is-stale', CANCELLED:'is-stale',
};
const TYPE_HINT = {
  PATH: 'A path this operation is allowed to touch. It is validated server-side.',
  TEXT: 'Free text, passed as a single argument, never as a shell command.',
  INTEGER: 'A whole number.',
  BOOLEAN: 'true or false.',
  ENUM: 'Pick one of the listed values.',
};

/** One parameter row. Values are always strings; booleans use 'true'/'false'. */
function ParameterField({parameter, value, disabled, onChange, ai}) {
  const id = `op-param-${parameter.name}`;
  const suggestions=fieldSuggestions(parameter,ai);
  const isBoolean = parameter.type === 'BOOLEAN';
  const isChoice = parameter.type === 'ENUM' && Array.isArray(parameter.choices) && parameter.choices.length > 0;
  const isNumber = parameter.type === 'INTEGER';
  const common = {
    id, name: parameter.name, value, disabled,
    'aria-describedby': `${id}-hint`, 'aria-required': parameter.required || undefined,
  };
  return (
    <div className={`op-field op-field-${String(parameter.type).toLowerCase()}`}>
      <label className="op-field-label" htmlFor={id}>
        {parameter.label}
        {parameter.required
          ? <span className="op-req"> (required)</span>
          : <span className="op-req op-req-optional"> (optional)</span>}
      </label>
      {isBoolean || isChoice ? (
        <select {...common} onChange={event => onChange(parameter.name, event.target.value)}>
          {isBoolean && <><option value="false">false</option><option value="true">true</option></>}
          {isChoice && parameter.choices.map(choice => (
            <option key={choice} value={choice}>{choice}</option>
          ))}
        </select>
      ) : (
        <input {...common} type={isNumber ? 'number' : 'text'}
          inputMode={isNumber ? 'numeric' : undefined}
          spellCheck={false} autoComplete="off" list={suggestions.length?`${id}-suggestions`:undefined}
          min={parameter.minimum??undefined} max={parameter.maximum??undefined} step={isNumber?1:undefined}
          onChange={event => onChange(parameter.name, event.target.value)} />
      )}
      {suggestions.length>0&&<datalist id={`${id}-suggestions`}>{suggestions.map(v=><option key={v} value={v}/>)}</datalist>}
      <details className="op-hint"><summary aria-label={`Help for ${parameter.label}`}>ⓘ</summary><p id={`${id}-hint`}>{TYPE_HINT[parameter.type] ?? ''}{parameter.minimum!=null?` Minimum ${parameter.minimum}.`:''}{parameter.maximum!=null?` Maximum ${parameter.maximum}.`:''}</p></details>
    </div>
  );
}

function TerminalInstruction({operation}) {
  const [copied, setCopied] = useState(false), [failed, setFailed] = useState(false);
  const command = interactiveCommand(operation);
  if (!command) return null;
  async function copy() {
    try { await navigator.clipboard.writeText(command); setCopied(true); setFailed(false); }
    catch { setFailed(true); }
  }
  return <div className="op-terminal"><p>Run locally in an interactive terminal:</p><pre>{command}</pre>
    <button type="button" className="op-button op-button-quiet" onClick={copy}>{copied ? 'Copied' : 'Copy terminal command'}</button>
    {failed && <p>Select and copy the command above; clipboard access is unavailable.</p>}
  </div>;
}

/** Description and effect list, collapsed behind a details toggle. */
function OperationDetails({operation}) {
  const effects = Array.isArray(operation.effects) ? operation.effects : [];
  if (!operation.description && effects.length === 0) return null;
  return (
    <details className="op-details">
      <summary>Details<span className="op-sr"> for {operation.label}</span></summary>
      {operation.description && <p className="op-desc">{operation.description}</p>}
      {effects.length > 0 && (
        <ul className="op-effects">
          {effects.map((effect, i) => <li key={i}>{effect}</li>)}
        </ul>
      )}
    </details>
  );
}

const clock = iso => {
  const t = Number.isFinite(Date.parse(iso)) ? Date.parse(iso) : null;
  return t === null ? '--:--:--' : new Date(t).toISOString().slice(11, 19);
};
const messageOf = error => {
  if (!error) return 'The request failed.';
  if (error.status === 401) return 'Session expired. Sign in to continue.';
  if (error.status === 403) return 'Not permitted to run this operation.';
  if(error.status===400)return 'Check required values and the configured allowed folders.';
  if(error.status===409)return 'The plan expired, its script changed, or another change is running. Review again when idle.';
  return error.message ? String(error.message) : 'The request failed.';
};
export default function OperationsPanel({operations = [], onPlan, onExecute, onJob, ai={}, user}) {
  const list = useMemo(() => (Array.isArray(operations) ? operations : []), [operations]);
  const [category, setCategory] = useState(null);
  const [selectedId, setSelectedId] = useState(null);
  const [values, setValues] = useState({});
  const [remembered,setRemembered]=useState(()=>readValues(browserStorage(),user));
  const [plan, setPlan] = useState(null);
  const [job, setJob] = useState(null);
  const [busy, setBusy] = useState(null); // 'plan' | 'run'
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);
  const [now, setNow] = useState(() => Date.now());

  const timer = useRef(null);
  const copyTimer = useRef(null);
  const formRef = useRef(null), planRef = useRef(null), jobRef = useRef(null);
  const inFlight = useRef(false);

  const selected = useMemo(
    () => list.find(operation => operation.id === selectedId) ?? null,
    [list, selectedId],
  );
  const planExpiry = plan ? Date.parse(plan.expiresAt) : NaN;
  const expired = plan ? !Number.isFinite(planExpiry) || planExpiry <= now : false;
  const unavailable=selected?.available===false;
  const runDisabled = !selected || !plan || expired || busy !== null || selected.available === false;

  // Fire one state update when a plan expires, so the Run button disables itself
  // without polling. Only pending plans are timed.
  useEffect(() => {
    if (!plan || !Number.isFinite(planExpiry)) return undefined;
    const ms = planExpiry - Date.now();
    if (ms <= 0) return undefined;
    const expiryTimer=setTimeout(() => setNow(Date.now()), ms + 50);
    return ()=>clearTimeout(expiryTimer);
  }, [plan, planExpiry]);

  useEffect(() => {
    if (!job || !ACTIVE_JOB_STATES.has(job.state) || typeof onJob !== 'function') return;
    let cancelled=false,handle;const id=job.id;
    async function poll(){
      try{const next=await onJob(id);if(!cancelled&&next?.id===id)setJob(next);}
      catch(e){if(!cancelled)setError(`Job status could not be read: ${messageOf(e)}`);}
      finally{if(!cancelled)handle=setTimeout(poll,POLL_MS);}
    }
    handle=setTimeout(poll,POLL_MS);
    return()=>{cancelled=true;clearTimeout(handle);};
  },[job?.id,job?.state,onJob]);

  useEffect(() => () => { clearTimeout(timer.current); clearTimeout(copyTimer.current); }, []);

  const reset = useCallback(() => {
    clearTimeout(timer.current); timer.current = null;
    setPlan(null); setJob(null); setError(''); setCopied(false);
  }, []);
  function selectOperation(operation) {
    if (!operation || operation.id === selectedId || busy!==null) return;
    reset(); // changing selection must never carry a plan or job across
    setSelectedId(operation.id);
    setValues(initialValues(operation,remembered,ai));
  }

  function changeValue(name, value) {
    setValues(old => ({...old, [name]: value}));
    setPlan(null); // editing always invalidates the approved plan
    setError('');
    setCopied(false);
  }

  async function preview() {
    if (!selected || inFlight.current) return;
    inFlight.current = true;
    setBusy('plan'); setError(''); setPlan(null);
    try {
      const next = typeof onPlan === 'function' ? await onPlan(selected.id, values) : null;
      setPlan(next && typeof next === 'object' && next.id ? next : null);
      setNow(Date.now());
      if (!next || !next.id) setError('No plan was returned. Nothing can be run.');
    } catch (e) {
      setError(`Review failed: ${messageOf(e)}`);
    } finally {
      inFlight.current = false; setBusy(null);
    }
  }

  async function run() {
    if (!plan || expired || inFlight.current) return;
    inFlight.current = true;
    setBusy('run'); setError(''); setJob(null); setCopied(false);
    try {
      const next = typeof onExecute === 'function' ? await onExecute(plan.id) : null;
      if (next && typeof next === 'object' && next.id) {
        setJob(next); setPlan(null);
        setRemembered(rememberValues(browserStorage(),user,selected,next.parameters??values));
        if (TERMINAL_JOB_STATES.has(next.state)) { clearTimeout(timer.current); timer.current = null; }
      } else {
        setError('The operation was not started. No job was returned.');
      }
    } catch (e) {
      setError(`Run failed: ${messageOf(e)}`);
      setJob(null);
    } finally {
      inFlight.current = false; setBusy(null);
    }
  }

  async function runReadOnly(operation=selected,input=values) {
    if(!operation||inFlight.current)return;
    inFlight.current=true;setBusy('run');setError('');setPlan(null);setJob(null);
    try{
      const next=await executeReadOnly(operation,input,onPlan,onExecute);
      if(!next?.id)throw Error('No job was returned.');
      setJob(next);setRemembered(rememberValues(browserStorage(),user,operation,next.parameters??input));
    }catch(e){setError(`Run failed: ${messageOf(e)}`);}
    finally{inFlight.current=false;setBusy(null);}
  }
  function forgetValues(){try{browserStorage().removeItem(valuesKey(user));}catch{}setRemembered({});if(selected){setValues(initialValues(selected,{},ai));setPlan(null);}}

  // Clipboard only on an explicit click, never on mount: output may be private.
  async function copyOutput() {
    if (!job?.output || !navigator?.clipboard?.writeText) return;
    try {
      await navigator.clipboard.writeText(JSON.stringify({operationId:job.operationId,parameters:job.parameters,state:job.state,exitCode:job.exitCode,startedAt:job.startedAt,finishedAt:job.finishedAt,output:job.output},null,2));
      setCopied(true);
      clearTimeout(copyTimer.current);
      copyTimer.current = setTimeout(() => setCopied(false), 3000);
    } catch {
      setError('Copying to the clipboard was blocked by the browser.');
    }
  }

  const categories = useMemo(() => {
    const groups = new Map();
    for (const operation of list) {
      const key = operation.category || 'Other';
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(operation);
    }
    return [...groups.entries()];
  }, [list]);

  const activeCategory = category ?? categories[0]?.[0];
  function selectCategory(next) {
    if (busy !== null || next === activeCategory) return;
    reset(); setSelectedId(null); setValues({}); setCategory(next);
  }

  const jobState = job ? (JOB_STATE_CLASS[job.state] ?? 'is-queued') : '';
  const jobKnown = job ? (JOB_STATE_TEXT[job.state] ?? job.state) : '';
  const jobOutput = typeof job?.output === 'string' && job.output.length > 0 ? job.output : '';
  const sections=new Map();
  for(const operation of list.filter(o=>o.category===activeCategory)){
    const name=operation.section||'Actions';if(!sections.has(name))sections.set(name,[]);sections.get(name).push(operation);
  }
  const expanded=<>      {selected && (
        <div ref={formRef} className="op-work" role="region" aria-label={`Form for ${selected.label}`}>


          {unavailable && <p className="notice" role="alert">{selected.reason || 'This operation is not available.'}</p>}

          <OperationDetails operation={selected} />
          <TerminalInstruction operation={selected} />

          {!unavailable && (
            <>
              <div className="op-fields">
                {(selected.parameters ?? []).map(parameter => (
                  <ParameterField key={parameter.name} parameter={parameter}
                    value={values[parameter.name] ?? ''} disabled={busy !== null}
                    onChange={changeValue} ai={ai} />
                ))}

              </div>

              <div className="op-actions">
                <button type="button" className="op-button op-button-run" disabled={busy!==null||!readyToRun(selected,values)} onClick={()=>selected.mode==='READ_ONLY'?runReadOnly():preview()}>
                  {busy?'Working…':selected.mode==='READ_ONLY'?'▶ Run now':'Review & run'}
                </button>
                <button type="button" className="op-button op-button-quiet" disabled={busy!==null} onClick={()=>{setValues(initialValues(selected,{},ai));setPlan(null);}}>Reset to defaults</button>
                <small className="op-action-note">{remembered[selected.id]?'Last used values':'Current settings / defaults'}{selected.mode==='MUTATION'?' · confirmation required':''}</small>
              </div>
            </>
          )}
        </div>
      )}
{error&&<p role="alert" className="notice">{error}</p>}      {plan && (
        <div ref={planRef} className={`op-plan${expired ? ' is-expired' : ''}`} role="region" aria-label="Execution plan">
          <div className="op-plan-head">
            <h3 className="op-plan-title">Plan for {plan.label}</h3>
            <span className={`badge ${expired ? 'is-error' : 'is-queued'}`}>
              {expired ? 'Expired' : `Expires ${clock(plan.expiresAt)} UTC`}
            </span>
          </div>
          {plan.summary && <p className="op-plan-summary">{plan.summary}</p>}
          {Array.isArray(plan.effects) && plan.effects.length > 0 && (
            <ul className="op-effects">
              {plan.effects.map((effect, i) => <li key={i}>{effect}</li>)}
            </ul>
          )}
          <div className="op-actions">
            <button type="button" className="op-button op-button-run" disabled={runDisabled} onClick={run}>
              {busy === 'run' ? 'Starting…' : expired ? 'Plan expired — review again' : 'Confirm & run'}
            </button>
            <button type="button" className="op-button op-button-quiet" disabled={busy !== null} onClick={reset}>
              Discard
            </button>
            {selected?.mode === 'MUTATION' && !expired && (
              <span className="op-action-note">This operation changes state on the host.</span>
            )}
          </div>
        </div>
      )}

      {job && (
        <div ref={jobRef} className={`op-job ${jobState}`} role="region" aria-label="Job status" aria-live="polite">
          <div className="op-job-head">
            <h3 className="op-job-title">Job</h3>
            <span className={`badge ${jobState}`}>{jobKnown}</span>
            {job.exitCode !== null && job.exitCode !== undefined && (
              <span className="op-job-exit">exit code {job.exitCode}</span>
            )}
          </div>
          <p className="op-job-meta">
            Started {job.startedAt ? `${clock(job.startedAt)} UTC` : '--:--:--'}
            {job.finishedAt ? ` · finished ${clock(job.finishedAt)} UTC` : ''}
          </p>
          {jobOutput ? (
            <>
              <pre className="op-output" tabIndex={0}>{jobOutput}</pre>
              <div className="op-actions">
                <button type="button" className="op-button op-button-quiet" onClick={copyOutput}>
                  {copied ? 'Copied' : 'Copy diagnostics'}
                </button>
                <span className="op-action-note">
                  Output may contain private file names. Copy only if you need it.
                </span>
              </div>
            </>
          ) : (
            <p className="notice">No output recorded for this job.</p>
          )}
          {job.state === 'SUCCEEDED' && !job.finishedAt && (
            <p className="notice" role="alert">
              Reported as succeeded, but no finish time was supplied.
            </p>
          )}
        </div>
      )}</>;
  return (
    <section className="ops" aria-label="Operations">
      <header className="ops-bar"><h2 className="ops-title">Actions</h2>
        <details className="op-details"><summary>ⓘ Values & execution</summary><p>Last used values are saved in this browser for your login, including selected paths. Secret fields are excluded. Read-only actions run immediately; changes require confirmation. Every run is validated by the server.</p><button className="op-button op-button-quiet" onClick={forgetValues}>Forget saved values</button></details>
      </header>
      {!list.length&&<p className="notice">No actions registered.</p>}
      <nav className="ops-tabs" aria-label="Action categories">
        {categories.map(([name,items])=><button type="button" key={name} aria-label={name} aria-pressed={name===activeCategory} disabled={busy!==null} onClick={()=>selectCategory(name)}>{name}<span>{items.length}</span></button>)}
      </nav>
      {[...sections].map(([section,items])=><section className="op-category" key={section} aria-label={section}>
        <h3 className="op-category-title">{section}</h3><div className="op-list">
          {items.map(operation=>{const active=selectedId===operation.id,readonly=operation.mode==='READ_ONLY',disabled=operation.available===false;return <article className={`op-row${active?' is-expanded':''}`} key={operation.id}>
            <div className="op-row-heading"><button type="button" className={`op-item${active?' is-active':''}`} aria-expanded={active} disabled={busy!==null} onClick={()=>active?(reset(),setSelectedId(null)):selectOperation(operation)}>
              <span className="op-item-label">{active?'▾':'▸'} {operation.label}</span><span className={`badge ${readonly?'is-readonly':'is-mutation'}`}>{disabled?'Setup needed':readonly?'Read only':'Changes state'}</span>
            </button>{readonly&&!active&&!disabled&&!operation.parameters?.length&&<button type="button" className="op-button op-quick-run" disabled={busy!==null} aria-label={`Run ${operation.label}`} onClick={()=>{if(!active)selectOperation(operation);runReadOnly(operation,initialValues(operation,remembered,ai));}}>▶ Run</button>}</div>
            {active&&<>{expanded}{operation.discovery&&<details className="op-discovery"><summary>ⓘ Script location</summary><p>{operation.discovery.source}</p><code>{operation.discovery.selectedPath||operation.discovery.reason}</code><p>Override: <code>{operation.discovery.property}</code></p><ol>{(operation.discovery.searchedPaths??[]).map(path=><li key={path}><code>{path}</code></li>)}</ol></details>}</>}
          </article>})}
        </div></section>)}
    </section>
  );
}
