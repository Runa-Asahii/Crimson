use crate::*;

use engine::*;
pub fn credentials(row:&mut V,key:&V)->Result<()>{if let Some(key)=key.as_str(){row["encryptedApiKey"]=if key.is_empty(){V::Null}else{json!(crypto::seal(key)?)}}Ok(())}
fn canonical_target(k:&str)->&'static str{
 match k{"presets"|"PRESET"=>"PRESET","cards"|"CHARACTER"=>"CHARACTER","books"|"LOREBOOK"=>"LOREBOOK","scripts"|"REGEX"=>"REGEX",_=>"PRESET"}
}
fn table_for_target(t:&str)->Option<&'static str>{
 match t{"PRESET"|"presets"=>Some("presets"),"CHARACTER"|"cards"=>Some("cards"),"LOREBOOK"|"books"=>Some("books"),"REGEX"|"scripts"=>Some("scripts"),_=>None}
}
pub fn snapshot(d:&mut V,k:&str,old:&V,label:&str)->Result<()>{
 if old.is_object(){db::put(d,"snapshots",json!({"id":uid(),"targetType":canonical_target(k),"targetId":old["id"],"summary":label,"payloadJson":old.to_string(),"createdAt":now()}))?}Ok(())
}
pub fn command(store:&db::Store,op:&str,v:&V)->Result<V>{
 let k=s(&v["kind"]);let id=&v["id"];
 match op{
 "lib.state"=>Ok(store.data()),
 "lib.defaults"=>{let mut defs=models::defaults();defs["PromptPreset"]=db::seeds::preset(false);defs["PromptPreset"]["isDefault"]=json!(false);Ok(defs)},
 "lib.demo"=>db::seeds::demo(store),
 "lib.cover"=>Ok(json!(db::seeds::cover(&store.root,num(id,0))?)),
 "lib.media"=>{let p=s(&v["path"]);ensure!(Path::new(p).metadata()?.len()<=64*1024*1024,"媒体文件超过 64MB 上限");Ok(json!(db::media::media(&store.root,&fs::read(p)?,k)?))},
 "lib.read"=>{let path=s(&v["path"]);let data=db::media::read_owned(&store.root,path)?;let mime=mime_guess::from_path(path).first_or_octet_stream();ensure!(mime.type_()=="image"||mime.type_()=="font"||path.ends_with(".ttf"));Ok(json!(format!("data:{mime};base64,{}",sync::crypto_envelope::enc(data))))},
 "lib.regex"=>Ok(json!(regex_engine::apply(&v["row"],s(&v["text"]),num(&v["depth"],0),&mut macro_engine::Macros::default())?)),
 "lib.lore"=>{let lines:Vec<String>=s(&v["text"]).lines().map(str::to_owned).collect();let input=if lines.is_empty(){vec![String::new()]}else{lines};Ok(json!(lorebook_engine::scan(&v["row"],&input,num(&v["turn"],1),&mut json!({}))))},
 "lib.preview"=>Ok(json!(macro_engine::DisplayMacroExpander::preview(s(&v["text"])))),
 "lib.prefs"=>store.edit(|d|{let mut patch=v["patch"].clone();ensure!(patch.is_object());for key in db::prefs::SYNC_DEVICE_LOCAL{patch.as_object_mut().unwrap().remove(key);}
 if let Some(tts)=patch.get_mut("ttsConfig"){credentials(tts,&v["key"])?}
 merge(&mut d["prefs"],&patch);Ok(V::Null)}),
 "lib.reset"=>store.edit(|d|{let def=db::prefs::init();for k in ["theme","fontSize","lineHeightMultiplier","paragraphCompact","cardOpacity","cardBorderVisible","cardRadiusDp","bgDim","bgBlurDp","useAvatarAsFallbackBg","globalBgPath","defaultBgPreset","autoOptionsEnabled","autoOptionsCount","autoOptionsStyle","autoOptionsCustomPrompt","autoOptionsMaxChars","autoOptionsDirectiveIds","fontPath","openingCurtain","rightDockExpanded","ctrlEnter"]{d["prefs"][k]=def[k].clone()}Ok(V::Null)}),
 "lib.rollback"=>store.edit(|d|{let snap=find(d,"snapshots",id).clone();let k=table_for_target(s(&snap["targetType"])).context("不支持的快照类型")?;let row=serde_json::from_str(s(&snap["payloadJson"]))?;snapshot(d,k,&find(d,k,&snap["targetId"]).clone(),"回滚前")?;db::put(d,k,row)?;Ok(V::Null)}),
 _=>store.edit(|d|{
 let pref=matches!(k,"imageProfiles"|"installedExtensions");ensure!(pref||db::TABLES.iter().any(|(_,key,_)|*key==k));
 let mut row=v["row"].clone();let target=if pref{&d["prefs"]}else{&*d};let old=find(target,k,if row.is_object(){&row["id"]}else{id}).clone();
 if op=="lib.save"&&matches!(k,"presets"|"cards")&&old.is_object()&&old!=row{snapshot(d,k,&old,"编辑前")?}
 let target=if pref{&mut d["prefs"]}else{d};
 match op{
 "lib.delete" if !b(&v["hard"])&&matches!(k,"cards"|"chats"|"nodes")=>{row=old;ensure!(row.is_object());row["deletedAt"]=json!(now())},
 "lib.delete"=>{
  ensure!(k!="presets"||list(&target[k]).len()>1,"请保留一个预设");
  ensure!(k!="personas"||list(&target[k]).len()>1,"请保留一个人设");
  let embedded_id=if k=="cards"{old["embeddedLorebookId"].as_str().map(str::to_owned)}else{None};
  let was_default=b(&old["isDefault"]);
  target[k].as_array_mut().context("表")?.retain(|x|sync::protocol::id(x)!=s(id));
  if was_default&&matches!(k,"presets"|"personas"|"profiles"){
   if let Some(arr)=target[k].as_array_mut(){if !arr.iter().any(|x|b(&x["isDefault"])){if let Some(first)=arr.first_mut(){first["isDefault"]=json!(true);}}}
  }
  if let Some(bid)=embedded_id{
   let still_used=list(&target["cards"]).iter().any(|c|c["embeddedLorebookId"]==bid||list(&c["linkedLorebookIds"]).iter().any(|x|s(x)==bid))
    ||list(&target["chats"]).iter().any(|ch|s(&ch["characterId"])!=s(id)&&list(&ch["linkedLorebookIds"]).iter().any(|x|s(x)==bid));
   if !still_used{
    if let Some(books)=target["books"].as_array_mut(){
     books.retain(|bk|!(s(&bk["id"])==bid&&!b(&bk["isGlobal"])));
    }
   }
  }
  return Ok(V::Null)
 },
 "lib.restore"=>{row=old;ensure!(row.is_object());row["deletedAt"]=V::Null;
  if k=="chats"{let cid=row["characterId"].clone();let mut owner=find(target,"cards",&cid).clone();if owner.is_object()&&!owner["deletedAt"].is_null(){owner["deletedAt"]=V::Null;db::put(target,"cards",owner)?;}}
 },
 "lib.save"=>{ensure!(row.is_object());
  let is_new=k!="variables"&&s(&row["id"]).is_empty();
  if is_new{row["id"]=json!(uid());row["createdAt"]=json!(now());}
  if k=="profiles"||k=="imageProfiles"{credentials(&mut row,&v["key"])?}
  for key in ["isDefault","isCopilotDefault"]{if b(&row[key]){for r in target[k].as_array_mut().context("表")?{r[key]=json!(false)}}}
 },_=>bail!("未知操作")}
 if row.get("updatedAt").is_some()||matches!(k,"cards"|"chats"|"nodes"|"profiles"|"presets"|"books"|"personas"){row["updatedAt"]=json!(now())}
 let id=row["id"].clone();db::put(target,k,row)?;Ok(id)
 })}
}
