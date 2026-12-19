use crate::*;

use tauri::{Emitter,Manager};
use crate::sync::Sync;
mod library_cmds;pub mod chat_cmds;mod card_io_cmds;mod network_cmds;mod extension_cmds;mod copilot_cmds;mod backup_cmds;mod sync_cmds;
pub fn safe_error(e:anyhow::Error)->String{
 let raw=e.to_string();
 let sanitized=engine::re(r"(?i)(bearer\s+|sk-|ant-|AIza)[A-Za-z0-9._-]{6,}").replace_all(&raw,"[已脱敏]").into_owned();
 if sanitized.starts_with("HTTP ")&&sanitized[5..].split_whitespace().next().unwrap_or("").parse::<u16>().is_ok(){return format!("{sanitized} · {}",engine::copilot::doctor(&sanitized))}
 if sanitized=="GENERATION_IN_PROGRESS"{return "生成期间无法同步或覆盖数据".into()}
 if let Some(err)=e.downcast_ref::<reqwest::Error>(){if err.is_timeout(){return engine::copilot::doctor("timeout").into()}if err.is_connect(){return engine::copilot::doctor("ECONNREFUSED").into()}}
 let has_cjk=sanitized.chars().any(|c|('\u{4e00}'..='\u{9fff}').contains(&c));
 if has_cjk&&sanitized.chars().count()<=140&&!sanitized.contains('\n'){return sanitized}
 "操作未完成，请检查配置、网络、数据格式和文件权限。".into()
}
async fn route(app:tauri::AppHandle,sync:Arc<Sync>,op:&str,v:V)->Result<V>{
 let store=sync.store.clone();
 match op.split('.').next().unwrap_or(""){
 "lib"|"chat"|"io"|"backup"=>{
  let op_s=op.to_owned();
  tokio::task::spawn_blocking(move||match op_s.split('.').next().unwrap_or(""){
   "lib"=>library_cmds::command(&store,&op_s,&v),
   "chat"=>chat_cmds::command(&store,&op_s,&v),
   "io"=>card_io_cmds::command(&store,&op_s,&v),
   _=>backup_cmds::command(&store,&op_s,&v),
  }).await?
 },
 "ext"=>extension_cmds::command(&store,op,&v).await,
 "net"=>network_cmds::command(&store,op,&v).await,
 "ai"=>copilot_cmds::command(&store,op,&v).await,
 "sync"=>sync_cmds::command(sync,op,v).await,
 "update"=>network::app_update::command(&app,&store,op,&v).await,
 "gen"=>service::generation::command(&app,&store,op,&v).await,
 _=>bail!("未知操作")}
}
#[tauri::command]
async fn dispatch(app:tauri::AppHandle,window:tauri::WebviewWindow,state:tauri::State<'_,Arc<Sync>>,op:String,args:V)->Result<V,String>{
 if window.label()!="main"{return Err("未授权".into())}
 route(app,state.inner().clone(),&op,args).await.map_err(safe_error)
}
pub fn run(){
 tauri::Builder::default()
 .plugin(
  tauri::plugin::Builder::<tauri::Wry,()>::new("subframe-guard")
   .js_init_script("if(window!==window.top&&!window.__TAURI_INTERNALS__){Object.defineProperty(window,'__TAURI_INTERNALS__',{value:{plugins:{}}});}")
   .build(),
 )
 .plugin(tauri_plugin_dialog::init()).plugin(tauri_plugin_notification::init())
 .register_uri_scheme_protocol("barroute-card",|ctx,r|service::uri_schemes::serve(&ctx.app_handle().state::<Arc<Sync>>().store,r.uri().path(),false))
 .register_uri_scheme_protocol("barroute-ext",|ctx,r|service::uri_schemes::serve(&ctx.app_handle().state::<Arc<Sync>>().store,r.uri().path(),true))
 .setup(|app|{
 let store=db::Store::new(db::app_root()?)?;let sync=Sync::new(store.clone());app.manage(sync.clone());let handle=app.handle().clone();
 let mut rx=store.changes.subscribe();tauri::async_runtime::spawn(async move{
  sync.restart(false);
  loop{match rx.recv().await{
   Ok(v)=>{let _=handle.emit("mutation",v);},
   Err(tokio::sync::broadcast::error::RecvError::Lagged(_))=>{let _=handle.emit("mutation",json!({"type":"refresh"}));},
   Err(_)=>break,
  }}
 });
 Ok(())})
 .invoke_handler(tauri::generate_handler![dispatch])
 .build(tauri::generate_context!()).expect("Crimson 启动失败")
 .run(|app,ev|{if matches!(ev,tauri::RunEvent::Exit){network::tts::stop(&app.state::<Arc<Sync>>().store);}});
}
