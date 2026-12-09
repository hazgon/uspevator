// Check every branch of the compiled Lite layout, including states hidden on first launch.
const fs = require('node:fs');
const vm = require('node:vm');

function checkLayout(path) {
  let model;
  const host = {
    ViewModel: function (definition) { model = definition; },
    _c: (name, props = {}, children = []) => ({ name, props, children }),
    _i: (_, build) => build()
  };
  vm.runInNewContext(fs.readFileSync(path, 'utf8'), host, { filename: path });
  const sheet = model.styleSheet.classSelectors;
  const view = Object.assign({}, model.data, model);

  function visit(node, parents) {
    if (!node) return;
    const classes = node.props.staticClass || [];
    const style = Object.assign({}, ...classes.map(c => sheet[c]), node.props.staticStyle);
    const box = { name: classes.join(' ') || node.name, style };
    if (node.props.onBubbleEvents && node.props.onBubbleEvents.click) {
      for (const ancestor of [...parents, box]) {
        for (const axis of ['width', 'height']) {
          if (!(parseFloat(ancestor.style[axis]) > 0)) {
            throw new Error(path + ': ' + box.name + ' has no tappable area inside ' + ancestor.name + ' without ' + axis);
          }
        }
      }
    }
    for (const child of node.children) visit(child, [...parents, box]);
  }
  visit(model.render.call(view), []);
}
for (const path of process.argv.slice(2)) checkLayout(path);
console.log('PASS compiled action and container dimensions');
