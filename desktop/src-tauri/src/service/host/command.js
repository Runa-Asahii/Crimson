
export class SlashCommand {
  constructor(props){ Object.assign(this, props || {}); }
  static fromProps(props){ return new SlashCommand(props); }
}
export default SlashCommand;
