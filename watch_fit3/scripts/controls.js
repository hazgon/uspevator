var checks = 0;
function check(v, label) {
  if (!v) throw new Error(label);
  checks++;
}
var page = {};
for (var f in definition.data) page[f] = definition.data[f];
for (var k in definition) if (typeof definition[k] === 'function') page[k] = definition[k];
page.onInit();
page.onShow();
check(bright[0] === true, 'request visible screen');
check(sent.length > 0 && sent[0].type === 'get', 'real SDK GET');
var sid = sent[0].session,
  n = 0,
  rev = 0,
  last = '';
function state(phase, title, o, g, total, more) {
  var m = {
    v: 1,
    session: sid,
    n: ++n,
    rev: ++rev,
    token: 'token' + rev,
    ack: last,
    result: last ? 'ok' : '',
    phase: phase,
    has: true,
    i: 0,
    total: total,
    risk: 'green',
    pos: 12,
    promise: now + 300000,
    forecast: now + 300000,
    end: now,
    undo: 0,
    k: 'a',
    o: o,
    g: g,
    title: title,
    next: 'Далее'
  };
  for (var key in more) m[key] = more[key];
  incoming({ message: JSON.stringify(m) });
  last = '';
}
function cmd(key, action) {
  var before = sent.length;
  page[key]();
  check(sent.length === before + 1 && sent[before].action === action, action + ' transmitted');
  last = sent[before].id;
  check(mem['fit3.cmd.v1'] === last, 'saved id before ' + action);
  return sent[before];
}
page.openSettings();
check(
  page.settings && page.soundText === 'Звук · выкл.' && page.vibText === 'Вибрация · вкл.',
  'defaults'
);
page.test();
advance(200);
check(motor.length === 2 && !played.length, 'haptic-only test before pairing');
page.sound();
page.vibration();
check(mem['fit3.alerts.v1'] === '10', 'independent switches persisted');
page.test();
check(played.length === 1 && motor.length === 2, 'audio-only test');
page.vibration();
page.back();
state('idle', '', 0, 0, 3, {});
check(page.ready && page.can, 'start allowed');
cmd('start', 'start');
check(!page.can && page.ready, 'wait for phone');
state('running', 'Рюкзак', 100, 1100, 3, {});
check(page.title === 'Рюкзак' && page.skip, 'running controls');
var startMotor = motor.length,
  startAudio = played.length;
advance(101);
advance(171);
check(
  motor.length === startMotor + 2 &&
    played.length === startAudio + 1 &&
    played[played.length - 1].indexOf('warning') >= 0,
  'paired threshold cues'
);
advance(1100);
check(
  motor[motor.length - 1] === 'long' && played[played.length - 1].indexOf('continuous') >= 0,
  'exhausted'
);
cmd('pause', 'pause');
state('paused', 'Рюкзак', -101, -1, 3, {});
var samples = motor.length;
advance(1800);
check(samples === motor.length && page.pauseLabel === 'Продолжить', 'paused');
cmd('skipTask', 'skip');
state('paused', 'Завтрак', 3000, 6000, 3, {});
cmd('pause', 'resume');
state('running', 'Завтрак', 3000, 6000, 3, {});
cmd('finish', 'finish');
state('running', 'Обувь', 50000, 60000, 3, { i: 2, undo: 8000 });
check(!page.skip && page.undo, 'last task and undo');
cmd('undoTask', 'undo');
state('running', 'Завтрак', 30000, 45000, 3, { i: 1 });
page.openSettings();
page.lock();
var before = sent.length;
page.finish();
check(lockedState() && sent.length === before, 'lock blocks command');
page.unlock();
check(page.confirm && lockedState(), 'first unlock tap changes no task');
page.unlock();
check(!page.confirm && lockedState(), 'second tap on same position cancels');
page.unlock();
page.confirmUnlock();
check(!lockedState() && mem['fit3.lock.v1'] === '0', 'unlock confirmation');
function lockedState() {
  return page.locked && !page.can;
}
page.onHide();
check(bright[bright.length - 1] === false && !active && !incoming, 'manual minimize releases UI');
page.onShow();
sid = sent[sent.length - 1].session;
check(!page.can && bright[bright.length - 1] === true, 'reopen waits for authoritative state');
state('done', '', 0, 0, 3, {});
cmd('repeat', 'repeat');
state('idle', '', 0, 0, 3, {});
check(page.ready, 'repeat waits for start');
cmd('start', 'start');
state('running', 'Рюкзак', 40000, 60000, 3, {});
advance(17000);
check(!page.can && page.status === 'Нет связи', 'offline cannot submit stale commands');
state('idle', '', 0, 0, 0, { has: false });
check(page.empty && !page.ready, 'empty');
cmd('add', 'add');
state('idle', '', 0, 0, 0, { has: false, result: 'phone' });
cmd('template', 'choose-template');
state('done', '', 0, 0, 3, {});
cmd('newList', 'new-plan');
state('running', 'Перерасход', -20000, -3000, 2, {});
cmd('estimate', 'remaining');
state('paused', 'Перерасход', -20000, -3000, 2, {});
page.onDestroy();
print('PASS ' + checks + ' packaged watch checks');
