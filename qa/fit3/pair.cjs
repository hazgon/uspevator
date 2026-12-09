const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const readline = require('node:readline');
const { spawn } = require('node:child_process');
const [classes, dir, hap] = process.argv.slice(2);
const phone = spawn('java', ['-cp', classes, 'com.watch.assistant.bridge.PairHarness', path.join(dir,'input.json'), hap],
    {stdio: ['pipe', 'pipe', 'inherit']});
const lines = readline.createInterface({input: phone.stdout})[Symbol.asyncIterator]();
const timeLimit = setTimeout(() => phone.kill(), 30000);
const watch = vm.createContext({print: console.log});
function run(file) { vm.runInContext(fs.readFileSync(file, 'utf8'), watch, {filename: file}); }
function scripts(name) { return path.resolve(__dirname, '../../watch_fit3/scripts', name); }
async function request(line) {
    phone.stdin.write(line + '\n');
    const next = await lines.next();
    assert(!next.done, 'phone exited before replying');
    return JSON.parse(next.value);
}
async function transmit(packet, flags = {}) {
    return request(JSON.stringify({wire: JSON.stringify(packet), ...flags}));
}
function incoming(result) {
    assert(result, 'watch should receive a reply');
    watch.incoming({message: JSON.stringify(result)});
}
function take() { assert(watch.sent.length, 'watch should send a packet'); return watch.sent.shift(); }
async function handshake(get, missingIdentity) {
    assert.equal(get.type, 'get');
    const challenge = await transmit(get, {omitIdentity: missingIdentity});
    assert.equal(challenge.type, 'pair');
    const rejected = await transmit({v:1,type:'pairAck',session:get.session,challenge:'0'.repeat(32)});
    assert.equal(rejected, null);
    incoming(challenge);
    const proof = take();
    assert.equal(proof.type, 'pairAck');
    return transmit(proof, {omitIdentity: missingIdentity});
}
async function tap(label, action, drop = false) {
    watch.tap(label);
    const command = take();
    assert.equal(command.action, action);
    const reply = await transmit(command);
    assert.equal(reply.ack, command.id);
    assert.equal(reply.result, 'ok');
    if (!drop) incoming(reply);
    return {command, reply};
}
(async () => {
    run(scripts('vendor/ace-view-model.js')); run(scripts('host.js'));
    run(path.join(dir,'app.js')); run(path.join(dir,'index.js'));
    watch.pageVM.onShow(); watch.advance(32);
    assert.equal(watch.routes[0], 'pages/plan/plan');
    watch.pageVM.onHide();
    run(path.join(dir,'plan.js')); run(scripts('screen.js'));
    watch.pageVM.onInit(); watch.pageVM.onShow(); watch.advance(120);
    const first = take();
    assert.equal(await transmit(first, {wrongSigner:true}), null);
    assert.equal(await transmit({v:1,type:'cmd',session:first.session,id:'before-pair',action:'start'}), null);
    incoming(await handshake(first, false));
    assert(watch.visible('Начать'));
    await tap('Начать', 'start');
    assert(watch.pageVM.title.startsWith('Дело') && watch.visible('Готово'));
    await tap('Пропустить', 'skip');
    assert.equal(watch.pageVM.title, 'Выйти');
    incoming(await request('pause-phone'));
    assert(watch.visible('Продолжить'));
    await tap('Продолжить', 'resume');
    const {command, reply} = await tap('Готово', 'finish', true);
    assert.equal((await request('stored')).completed, 1);
    assert.equal((await transmit(command)).rev, reply.rev);
    assert.equal((await request('stored')).completed, 1);
    watch.pageVM.onHide(); await request('disconnect');
    watch.pageVM.onShow(); watch.advance(120);
    const recover = take();
    assert.equal(recover.id, command.id);
    incoming(await handshake(recover, true));
    assert.equal(watch.mem['fit3.cmd.v1'], '');
    assert(watch.pageVM.title.startsWith('Дело') && watch.visible('Готово'));
    await tap('Готово', 'finish');
    assert.equal((await request('stored')).phase, 'done');
    await tap('Повторить', 'repeat');
    assert.equal((await request('stored')).archived, 1);
    await tap('Начать','start');
    assert.equal((await request('stored')).phase, 'running');
    console.log('PASS packaged Fit 3 + personal Assistant frames and handshake + Android saved plan: start, skip, phone pause, resume, finish, lost reply, reconnect, repeat');
})().catch(err => {console.error(err); process.exitCode = 1;}).finally(() => { clearTimeout(timeLimit); phone.stdin.end(); });
