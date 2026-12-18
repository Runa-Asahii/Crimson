use crate::*;

use network::extension_installer::*;
pub async fn command(store:&db::Store,op:&str,v:&V)->Result<V>{let id=s(&v["id"]);match op{
 "ext.git"=>git_with_branch(store,s(&v["url"]),s(&v["branch"]),id).await,
 "ext.remove"=>remove(store,id),
 "ext.prompt"=>{store.injections.lock()[s(&v["key"])]=v.clone();Ok(V::Null)},
 "ext.injections"=>Ok(store.injections.lock().clone()),
 "ext.clear"=>{*store.injections.lock()=json!({});Ok(V::Null)},
 "ext.settings"=>{ensure!(serde_json::from_str::<V>(s(&v["settings"]))?.is_object());store.edit(|d|{d["prefs"]["extensionSettingsJson"]=v["settings"].clone();Ok(V::Null)})},
 _=>bail!("未知操作")}}
