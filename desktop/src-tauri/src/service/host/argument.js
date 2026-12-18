
export const ARGUMENT_TYPE = { STRING:'string', NUMBER:'number', BOOLEAN:'boolean', LIST:'list', DICTIONARY:'dictionary', CLOSURE:'closure', RANGE:'range' };
export class SlashCommandArgument {
  constructor(props){ Object.assign(this, props || {}); }
  static fromProps(props){ return new SlashCommandArgument(props); }
}
export class SlashCommandNamedArgument extends SlashCommandArgument {
  static fromProps(props){ return new SlashCommandNamedArgument(props); }
}
export default SlashCommandArgument;
