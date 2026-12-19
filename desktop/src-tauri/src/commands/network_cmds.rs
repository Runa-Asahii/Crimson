use crate::*;

use network::*;
pub async fn command(store:&db::Store,op:&str,v:&V)->Result<V>{
 match op{
 "net.models"=>{let mut row=v["row"].clone();super::library_cmds::credentials(&mut row,&v["key"])?;providers::models(&row).await},
 "net.scan"=>lan_scanner::scan(v).await.map(V::Array),
 "net.tts"=>tts::speak(store,s(&v["text"])).await,
 "net.stop"=>{tts::stop(store);Ok(V::Null)},
 "net.image"=>{let d=store.data();let req_id=s(&v["id"]);
 let mut p=if req_id=="__public_flux__"{json!({"type":"PUBLIC_FLUX"})}
  else if req_id=="__reuse__"{json!({"type":"AUTO_REUSE_CHAT"})}
  else if req_id.is_empty(){V::Null}
  else{engine::active(&d["prefs"],"imageProfiles",&v["id"]).clone()};
 if p.is_null()||p["type"]=="AUTO_REUSE_CHAT"{
  let chat=engine::active(&d,"profiles",&v["connection"]).clone();
  if image_gen::can_reuse_chat_profile(&chat){
   let mut reused=chat;
   if s(&p["modelId"]).is_empty(){reused["modelId"]=json!(image_gen::reused_model_hint(&reused));}else{reused["modelId"]=p["modelId"].clone();}
   if !s(&p["negativePrompt"]).is_empty(){reused["negativePrompt"]=p["negativePrompt"].clone();}
   reused["type"]=json!("AUTO_REUSE_CHAT");
   p=reused;
  }else if req_id=="__reuse__"||p["type"]=="AUTO_REUSE_CHAT"{
   bail!("当前对话模型不支持直接复用生图，请切换公共 Flux 或独立生图接口")
  }else{p=json!({"type":"PUBLIC_FLUX"});}
 }
 ensure!(p["type"]!="PUBLIC_FLUX"||b(&d["prefs"]["enablePublicFlux"])&&b(&v["consent"]),"公共生图需明确授权");
 let bytes=image_gen::generate(&p,v).await?;Ok(json!(db::media::media(&store.root,&bytes,"image")?))},
 _=>bail!("未知操作")
 }
}
