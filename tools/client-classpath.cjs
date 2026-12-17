// Developer helper: prints the class path of a Minecraft client (jar + libraries from the launcher folder) for
// tools/MobModelDump.java. Usage: node tools/client-classpath.cjs <client.jar> <version> [extra library folder]
const fs = require('fs'), path = require('path');
const [jar, ver, extra] = process.argv.slice(2);
const MC = path.join(process.env.APPDATA, '.minecraft');
const version = JSON.parse(fs.readFileSync(path.join(MC, 'versions', ver, ver + '.json'), 'utf8'));
const out = [jar];
for (const lib of version.libraries) {
  const a = lib.downloads && lib.downloads.artifact;
  if (!a || /natives/.test(lib.name)) continue;
  let file = path.join(MC, 'libraries', a.path);
  if (!fs.existsSync(file) && extra) file = path.join(extra, a.path);
  if (fs.existsSync(file)) out.push(file);
}
process.stdout.write(out.join(path.delimiter));
