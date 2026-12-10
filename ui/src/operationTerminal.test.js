import test from 'node:test';
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {interactiveCommand} from './operationTerminal.js';
test('native wizard commands quote hostile filenames literally', () => {
  const path = "/tmp/a ' quoted $(false) `false` script.sh";
  const cmd = interactiveCommand({id:'workspace.create',discovery:{selectedPath:path}});
  const argv = execFileSync('/bin/bash',['-c', `capture(){ printf '%s\\0' "$@"; }; capture ${cmd}`]);
  assert.deepEqual(argv.toString().split('\0').slice(0,-1),['bash',path,'configure']);
});
test('only registered interactive wizards have terminal commands', () => {
  assert.equal(interactiveCommand({id:'ai.setup',discovery:{selectedPath:'/tmp/install.sh'}}),"bash '/tmp/install.sh'");
  assert.equal(interactiveCommand({id:'__proto__',discovery:{selectedPath:'/tmp/script.sh'}}),null);
  assert.equal(interactiveCommand({id:'ai.start',discovery:{selectedPath:'/tmp/start.sh'}}),null);
  assert.equal(interactiveCommand({id:'ai.setup',discovery:{selectedPath:'/tmp/bad\n.sh'}}),null);
  assert.equal(interactiveCommand({id:'workspace.create'}),null);
});
