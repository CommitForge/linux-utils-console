import React,{useEffect,useState} from 'react';
import {apiFetch} from '../../dashboard-app/src/main/resources/static/js/api.js';
export default function JobHistory(){
 const [open,setOpen]=useState(false),[jobs,setJobs]=useState([]),[error,setError]=useState('');
 useEffect(()=>{let stopped=false,timer;async function refresh(){try{const value=await apiFetch('/api/operations/jobs');if(!stopped){setJobs(value);setError('');}}catch{if(!stopped)setError('Job history unavailable.');}finally{if(!stopped)timer=setTimeout(refresh,3000);}}if(open)refresh();return()=>{stopped=true;clearTimeout(timer);};},[open]);
 async function cancel(id){try{await apiFetch('/api/operations/jobs/'+encodeURIComponent(id)+'/cancel',{method:'POST'});setJobs(await apiFetch('/api/operations/jobs'));}catch{setError('Could not cancel this job.');}}
 return <section className="job-history"><button onClick={()=>setOpen(!open)} aria-expanded={open}>{open?'Hide':'Show'} job history</button>{open&&<><p role="status">{error}</p>{jobs.length===0&&<p>No jobs recorded in this process.</p>}{jobs.map(job=><details key={job.id}><summary>{job.operationId} · {job.state} {job.exitCode!=null?`· exit ${job.exitCode}`:''}</summary>{['RUNNING','QUEUED'].includes(job.state)&&<button onClick={()=>cancel(job.id)}>Cancel job</button>}<pre>{job.output||'No output yet.'}</pre></details>)}</>}</section>;
}
