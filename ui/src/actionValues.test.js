import test from 'node:test';
import assert from 'node:assert/strict';
import {initialValues,readValues,rememberValues,fieldSuggestions,executeReadOnly,readyToRun,valuesKey} from './actionValues.js';
const store=()=>{const data=new Map();return {getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)}};
const op={id:'ai.context',mode:'READ_ONLY',parameters:[{name:'input.model',type:'TEXT',required:true,pattern:'[A-Za-z0-9._:/-]+'},{name:'input.context',type:'INTEGER',required:true,minimum:1024,maximum:1048576,defaultValue:'65536',suggestions:['65536','524288','9999999']} ]};
test('current values prefill, valid remembered values win, obsolete bounds fall back',()=>{
 assert.deepEqual(initialValues(op,{}, {model:'example:latest',configuredContext:524288}),{'input.model':'example:latest','input.context':'524288'});
 assert.equal(initialValues(op,{[op.id]:{'input.context':'131072'}},{configuredContext:524288})['input.context'],'131072');
 assert.equal(initialValues(op,{[op.id]:{'input.context':'9999999'}},{configuredContext:524288})['input.context'],'524288');
 assert.deepEqual(fieldSuggestions(op.parameters[1],{}),['65536','524288']);
});
test('saved values are user scoped; unknown fields, secrets and control characters excluded',()=>{
 const s=store(),operation={id:'example',parameters:[{name:'input.folder',type:'PATH'},{name:'input.password',type:'TEXT'},{name:'input.secret',type:'SECRET_REFERENCE'},{name:'input.label',type:'TEXT'}]};
 rememberValues(s,'alice',operation,{'input.folder':'/example/project','input.password':'private','input.secret':'ref','input.label':'bad\nlabel','extra':'untrusted'});
 assert.deepEqual(readValues(s,'alice'),{example:{'input.folder':'/example/project'}});
 assert.deepEqual(readValues(s,'bob'),{});s.setItem(valuesKey('alice'),'{');assert.deepEqual(readValues(s,'alice'),{});
 assert.deepEqual(readValues(null,'alice'),{});
});
test('enum changes and invalid required inputs do not become runnable',()=>{
 const operation={id:'example',parameters:[{name:'input.mode',type:'ENUM',choices:['new'],required:true}]};
 assert.deepEqual(initialValues(operation,{example:{'input.mode':'old'}}),{'input.mode':'new'});
 assert.equal(readyToRun(op,{'input.model':'example:latest','input.context':'12'}),false);
 assert.equal(readyToRun(op,{'input.model':'example:latest','input.context':'524288'}),true);
});
const plan={id:'p',operationId:op.id,mode:'READ_ONLY',expiresAt:new Date(Date.now()+60000).toISOString()};
test('read-only Run obtains and executes exactly one validated plan',async()=>{
 const calls=[];const job=await executeReadOnly(op,{},async(id,values)=>{calls.push(['plan',id]);return plan;},async id=>{calls.push(['execute',id]);return {id:'job'};});
 assert.equal(job.id,'job');assert.deepEqual(calls,[['plan',op.id],['execute','p']]);
});
test('mutation, mismatched and expired plans never auto-execute',async()=>{
 let executions=0;const execute=async()=>executions++;
 await assert.rejects(executeReadOnly({...op,mode:'MUTATION'},{},async()=>plan,execute));
 for(const invalid of [{...plan,operationId:'other'},{...plan,mode:'MUTATION'},{...plan,expiresAt:'invalid'},{...plan,expiresAt:new Date(0).toISOString()}])await assert.rejects(executeReadOnly(op,{},async()=>invalid,execute));
 assert.equal(executions,0);
});

test('stored form history respects its total size budget',()=>{
 const s=store();const parameters=Array.from({length:20},(_,i)=>({name:`input.field${i}`,type:'TEXT'}));
 for(let i=0;i<20;i++)rememberValues(s,'alice',{id:`example.${i}`,parameters},Object.fromEntries(parameters.map(p=>[p.name,'x'.repeat(1000)])));
 assert.ok(s.getItem(valuesKey('alice')).length<=131072);
 assert.ok(readValues(s,'alice')['example.19']);
});
