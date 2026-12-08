const fs = require('fs'),
  vm = require('vm'),
  core = fs.readFileSync(require('path').join(__dirname, '../../build_uspevator/core.js'), 'utf8');
const x = vm.createContext({ t: (s) => s });
vm.runInContext(core, x);
const test = vm.runInContext(
  "(()=>{const s=emptyState();s.settings.sound=false;s.templates=[{name:'Мой шаблон',tasks:[]}];s.tasks=[makeTask({name:'Дело '+('📓'.repeat(650)),firstStep:'Шаг '+('А'.repeat(400)),minTime:1,maxTime:3},'first'),makeTask({name:'Выйти',firstStep:'Ключи',minTime:3,maxTime:4},'second')];return s;})()",
  x
);
if (process.argv[2] === 'verify') {
  const fin = JSON.parse(fs.readFileSync(require('path').join(process.argv[3], 'done.json'))),
    java = JSON.parse(fs.readFileSync(require('path').join(process.argv[3], 'repeat.json')));
  x.state = fin;
  const ref = JSON.parse(JSON.stringify(vm.runInContext('Timer.repeatPlan(state)', x)));
  require('node:assert/strict').deepEqual(java, ref);
  console.log('PASS native Repeat is identical to Android/WebView core');
} else fs.writeFileSync(require('path').join(process.argv[3], 'input.json'), JSON.stringify(test));
