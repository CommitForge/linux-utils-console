import {copyFile, mkdir, readdir, rename, rm} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import path from 'node:path';
const ui=fileURLToPath(new URL('../',import.meta.url));
const target=path.resolve(ui,'../dashboard-app/src/main/resources/static');
const assets=path.join(target,'assets');
await mkdir(assets,{recursive:true});
const files=await readdir(path.join(ui,'dist/assets'),{withFileTypes:true});
for(const file of files){
  if(!file.isFile()||!/^console-[A-Za-z0-9_-]+\.(js|css)$/.test(file.name))throw Error('Unexpected frontend build output');
  await copyFile(path.join(ui,'dist/assets',file.name),path.join(assets,file.name));
}
// Publish the entry point after its assets; remove obsolete generated bundles from build inputs.
const temporary=path.join(target,'.index.html.build');
try{await copyFile(path.join(ui,'dist/index.html'),temporary);await rename(temporary,path.join(target,'index.html'));}
finally{await rm(temporary,{force:true});}
console.log('Installed React build into dashboard-app static resources.');

const current=new Set(files.map(file=>file.name));
for(const old of await readdir(assets,{withFileTypes:true})){
  if(old.isFile()&&/^console-[A-Za-z0-9_-]+\.(js|css)$/.test(old.name)&&!current.has(old.name))await rm(path.join(assets,old.name));
}
