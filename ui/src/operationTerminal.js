// Display-only native wizard commands. Web requests never execute these strings.
const words = {'ai.setup': [], 'workspace.create': ['configure'], 'workspace.editor': ['editor']};
const quote = value => "'" + value.replaceAll("'", "'\"'\"'") + "'";
export function interactiveCommand(operation) {
  const args = Object.hasOwn(words, operation?.id) ? words[operation.id] : null, path = operation?.discovery?.selectedPath;
  if (!args || typeof path !== 'string' || !path.startsWith('/') || /[\x00-\x1f\x7f]/.test(path)) return null;
  return ['bash', quote(path), ...args].join(' ');
}
