// A new VM process reads settings written by an earlier session.
mem['fit3.alerts.v1'] = '10';
mem['fit3.lock.v1'] = '1';
mem['fit3.cmd.v1'] = 'previous-request';
var page = {},
  checks = 0;
function check(v, label) {
  if (!v) throw new Error(label);
  checks++;
}
for (var key in definition.data) page[key] = definition.data[key];
for (var method in definition)
  if (typeof definition[method] === 'function') page[method] = definition[method];
page.onInit();
check(
  page.locked &&
    !page.can &&
    page.soundText === 'Звук · вкл.' &&
    page.vibText === 'Вибрация · выкл.',
  'persisted settings in a new process'
);
check(sent[0].id === 'previous-request', 'look up previous command, never replay it');
var sid = sent[0].session,
  seq = 0;
function put(phase, i, total, has) {
  incoming({
    message: JSON.stringify({
      v: 1,
      session: sid,
      n: ++seq,
      rev: seq,
      token: 'x',
      ack: 'previous-request',
      result: 'ok',
      phase: phase,
      has: has,
      title: 'Задача',
      next: 'Выйти',
      i: i,
      total: total,
      promise: now + 30000,
      forecast: now + 50000,
      end: now,
      undo: 0,
      pos: 15,
      risk: 'green',
      o: 25000,
      g: 50000,
      k: 'clock'
    })
  });
}
function texts(node, a) {
  if (!node) return;
  if (Array.isArray(node)) {
    for (var i = 0; i < node.length; i++) texts(node[i], a);
    return;
  }
  var x = node.props && node.props.attrs;
  if (x && x.value !== undefined) a.push(typeof x.value === 'function' ? x.value() : x.value);
  texts(node.children, a);
}
var actions = [
  'Готово',
  'Пропустить',
  'Пауза',
  'Продолжить',
  'Начать',
  'Новый список',
  'Повторить',
  'Добавить задачу',
  'Выбрать шаблон'
];
function buttons(expected) {
  var a = [];
  texts(page.render(page), a);
  for (var i = 0; i < actions.length; i++)
    check(
      a.indexOf(actions[i]) >= 0 === expected.indexOf(actions[i]) >= 0,
      'visible ' + actions[i]
    );
}
put('running', 0, 2, true);
buttons([]);
page.unlock();
page.confirmUnlock();
buttons(['Готово', 'Пропустить', 'Пауза']);
put('paused', 0, 2, true);
buttons(['Готово', 'Пропустить', 'Продолжить']);
put('running', 1, 2, true);
buttons(['Готово', 'Пауза']);
put('done', 2, 2, true);
buttons(['Новый список', 'Повторить']);
put('idle', 0, 2, true);
buttons(['Начать']);
put('idle', 0, 0, false);
buttons(['Добавить задачу', 'Выбрать шаблон']);
page.onDestroy();
print('PASS ' + checks + ' cold-start and rendered-button checks');
