pg.onInit();
pg.$render();
pg.onShow();
jobs.shift()();
rx({
  message: JSON.stringify({
    v: 1,
    session: output.session,
    n: 1,
    rev: 1,
    token: 'x',
    phase: 'running',
    title: 'Рюкзак',
    has: true,
    i: 0,
    total: 2,
    risk: 'green',
    pos: 25,
    o: 20000,
    g: 30000,
    k: 'g',
    promise: time + 1000,
    forecast: time,
    end: 0,
    undo: 0
  })
});
labels = [];
pg.$render();
if (labels.indexOf('Пропустить') < 0) throw new Error('skip');
pg.finish();
if (output.action !== 'finish') throw new Error('done');
print('PASS active plan rendered and Done sent with the ACE Lite ViewModel');
