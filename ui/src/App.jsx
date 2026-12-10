import React, {useCallback, useEffect, useRef, useState} from 'react';
import Overview from './Overview.jsx';
import OperationsPanel from './OperationsPanel.jsx';
import JobHistory from './JobHistory.jsx';
import {apiFetch, fetchSession} from '../../dashboard-app/src/main/resources/static/js/api.js';
import {snapshotFromSamples, mergeSampleGroups} from './snapshot.js';
const initial={status:'loading',updatedAt:null,scope:'UNKNOWN',metrics:[],ai:{}};
export default function App(){
  const [page,setPage]=useState('monitor'),[operations,setOperations]=useState([]),[operationError,setOperationError]=useState('');
  const [snapshot,setSnapshot]=useState(initial),[mode,setMode]=useState('system'),[session,setSession]=useState(null),[error,setError]=useState('');
  const samples=useRef({});
  const [historyLoading,setHistoryLoading]=useState(false),[historyLoaded,setHistoryLoaded]=useState(false),[historyError,setHistoryError]=useState('');
  useEffect(()=>{
    let stopped=false,timer,identityLoaded=false;
    async function refresh(){
      try{
        if(!identityLoaded){const identity=await fetchSession();if(!stopped)setSession(identity);identityLoaded=true;}
        const payload=await apiFetch('/api/metrics/snapshot');
        if(!stopped){samples.current=mergeSampleGroups(samples.current,payload.samples);setSnapshot(snapshotFromSamples(samples.current,Date.now(),payload.ai));setError('');}
      }catch(e){if(!stopped){setSnapshot(old=>({...old,status:'error',ai:{...old.ai,state:'STALE',reason:'Connection interrupted; showing retained observations.'},metrics:old.metrics.map(m=>({...m,state:m.state==='AVAILABLE'?'STALE':m.state}))}));setError(e.status===401?'Session expired. Sign in to resume.':'Measurements unavailable. Retrying…');}}
      finally{if(!stopped)timer=setTimeout(refresh,5000);}
    }
    refresh();return()=>{stopped=true;clearTimeout(timer);};
  },[]);
  const loadHistory=useCallback(async()=>{
    setHistoryLoading(true);setHistoryError('');
    try{const payload=await apiFetch('/api/metrics/snapshot?history=true');
      samples.current=mergeSampleGroups(samples.current,payload.samples);
      setSnapshot(snapshotFromSamples(samples.current,Date.now(),payload.ai));setHistoryLoaded(true);
    }catch{setHistoryError('Retained history unavailable. Current observations continue.');}
    finally{setHistoryLoading(false);}
  },[]);
  const canOperate=session?.roles?.some(role=>['ADMIN','OPERATOR'].includes(role))??false;
  useEffect(()=>{let stopped=false;if(canOperate)apiFetch('/api/operations/catalog').then(value=>{if(!stopped)setOperations(value);}).catch(()=>{if(!stopped)setOperationError('Action catalog unavailable.');});return()=>{stopped=true;};},[canOperate]);
  const onPlan=useCallback((operationId,values)=>apiFetch('/api/operations/plan',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({operationId,values})}),[]);
  const onExecute=useCallback(planId=>apiFetch('/api/operations/execute',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({planId})}),[]);
  const onJob=useCallback(jobId=>apiFetch('/api/operations/jobs/'+encodeURIComponent(jobId)),[]);
  async function signOut(){
    try{const csrf=await apiFetch('/api/session/csrf');if(csrf.headerName!=='X-CSRF-TOKEN'||typeof csrf.token!=='string')throw Error();
      const form=document.createElement('form');form.method='POST';form.action='/logout';const input=document.createElement('input');input.type='hidden';input.name='_csrf';input.value=csrf.token;form.append(input);document.body.append(form);form.submit();
    }catch{setError('Could not sign out. Retry.');}
  }
  return <><header className="dashboard-header" style={{display:'flex',justifyContent:'space-between',alignItems:'center',flexWrap:'wrap',gap:12,padding:'12px 24px',background:'#0b1420',color:'#dce8f4',fontFamily:'system-ui'}}><strong>Linux Utils Console</strong><div><span>{session?.roles?.join(' · ')||'Connecting'}</span> <small className="build-id">{session?.buildId?`Build ${session.buildId}`:''}</small> <button onClick={signOut}>Sign out</button></div></header>{error&&<div role="alert" style={{padding:12,background:'#473611',color:'#fff'}}>{error} {error.startsWith('Session')&&<a href="/login">Sign in</a>}</div>}<nav className="app-nav" aria-label="Dashboard sections"><button aria-pressed={page==='monitor'} onClick={()=>setPage('monitor')}>◉ Monitor</button>{canOperate&&<button aria-pressed={page==='actions'} onClick={()=>setPage('actions')}>▶ Actions</button>}</nav>{page==='actions'&&canOperate?<><div className="operations-error" role="status">{operationError}</div><OperationsPanel operations={operations} onPlan={onPlan} onExecute={onExecute} onJob={onJob} ai={snapshot.ai} user={session?.username??session?.user}/><JobHistory/></>:<Overview snapshot={snapshot} mode={mode} onModeChange={setMode} onLoadHistory={loadHistory} historyLoading={historyLoading} historyLoaded={historyLoaded} historyError={historyError}/>}<footer style={{padding:'16px 24px',color:'#9aadc1',fontSize:12}}><details><summary>Development preview · GPLv3 · No warranty</summary><p>Copyright © 2026 Linux Utils Console contributors. You may redistribute and modify this software under GPL version 3. It is provided AS IS; to the extent permitted by law, contributors accept no liability for unwanted effects. Review changes and keep backups.</p><a href="https://www.gnu.org/licenses/gpl-3.0.html" target="_blank" rel="noopener noreferrer">Read the GPLv3 license</a></details></footer></>;
}
