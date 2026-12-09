var page = pageVM, checks = 0;
function check(value, label) {
  if (!value) throw new Error(label);
  checks++;
}
function find(node, text) {
  if (!node) return null;
  var attrs = node.props && node.props.attrs;
  if (attrs && (typeof attrs.value === 'function' ? attrs.value() : attrs.value) === text) return node;
  for (var i = 0; node.children && i < node.children.length; i++) {
    var hit = find(node.children[i], text);
    if (hit) return hit;
  }
  return null;
}
function visible(text) { return !!find(page.$render(), text); }
function tap(text) {
  var node = find(page.$render(), text);
  check(node && node.props.onBubbleEvents && typeof node.props.onBubbleEvents.click === 'function',
    'missing rendered click handler for ' + text);
  node.props.onBubbleEvents.click();
}
