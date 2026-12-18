
export class SlashCommandParser {
  static commands = {};
  static addCommandObject(cmd) {
    if (!cmd) return;
    const name = cmd.name || (cmd.aliases && cmd.aliases[0]);
    if (name) {
      SlashCommandParser.commands[name] = cmd;
      window.__ST_HOST__.registerSlash(name, cmd.callback);
    }
  }
}
export default SlashCommandParser;
