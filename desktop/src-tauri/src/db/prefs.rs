use crate::*;

pub const SYNC_DEVICE_LOCAL:[&str;4]=["syncDeviceId","syncDeviceName","syncServerEnabled","syncPort"];
pub const UPDATE_LOCAL:[&str;4]=["autoCheckAppUpdates","ignoredUpdateVersion","lastUpdateCheckAt","lastNotifiedUpdateVersion"];
pub const BACKUP_STRIP_LOCAL:[&str;8]=["syncDeviceId","syncDeviceName","syncServerEnabled","syncPort","autoCheckAppUpdates","ignoredUpdateVersion","lastUpdateCheckAt","lastNotifiedUpdateVersion"];
pub const LOCAL:[&str;11]=["syncDeviceId","syncDeviceName","syncServerEnabled","syncPort","ready","notificationAsked","ctrlEnter","autoCheckAppUpdates","ignoredUpdateVersion","lastUpdateCheckAt","lastNotifiedUpdateVersion"];
pub fn init()->V{let mut p=json!(models::PreferencesState::default());p["syncDeviceId"]=json!(uid());p["syncDeviceName"]=json!(std::env::var("COMPUTERNAME").unwrap_or("Windows".into()));p}
pub fn portable_view(p:&V)->V{let mut out=p.clone();if let Some(o)=out.as_object_mut(){for k in LOCAL{o.remove(k);}}out}
pub fn migrate_if_needed(p:&mut V){
 if num(&p["uiSchemaVersion"],1)>=2{return}
 let fs=fnum(&p["fontSize"],13.5);if (14.4..=16.5).contains(&fs){p["fontSize"]=json!(13.5);}
 p["lineHeightMultiplier"]=json!(1.48);p["paragraphCompact"]=json!(true);p["cardOpacity"]=json!(0.72);
 p["cardBorderVisible"]=json!(false);p["bgDim"]=json!(0.24);p["defaultBgPreset"]=json!(1);
 p["autoOptionsEnabled"]=json!(true);p["uiSchemaVersion"]=json!(2);
}
pub fn keep(local:&V,remote:&mut V){for k in LOCAL{if let Some(x)=local.get(k){remote[k]=x.clone()}}}
pub fn secrets(v:&mut V, mut visit:impl FnMut(&mut V,&str)->Result<()>)->Result<()>{
 for (k,prefix) in [("profiles",""),("imageProfiles","img:")]{if k!="profiles"&&!v["prefs"].is_object(){continue}let a=if k=="profiles"{&mut v[k]}else{&mut v["prefs"][k]};if let Some(profiles)=a.as_array_mut(){for p in profiles{let id=format!("{prefix}{}",s(&p["id"]));visit(p,&id)?}}}
 if v["prefs"]["ttsConfig"].is_object(){visit(&mut v["prefs"]["ttsConfig"],"tts:openai")?}Ok(())
}
pub fn strip(v:&mut V,include:bool,backup:bool)->Result<V>{
 let mut keys=json!({});secrets(v,|p,id|{
 if include{if p["encryptedApiKey"].is_string(){keys[id]=json!(crypto::open(s(&p["encryptedApiKey"]))?)}
 if !backup && p["extraHeaders"].is_object(){keys[format!("headers:{id}")]=p["extraHeaders"].clone();}}
 p["encryptedApiKey"]=V::Null;if !(include&&backup)&&p.get("extraHeaders").is_some(){p["extraHeaders"]=json!({})}Ok(())})?; Ok(keys)
}
pub fn recover(local:&V,remote:&mut V,keys:&V)->Result<()>{
 let mut prev=HashMap::new();secrets(&mut local.clone(),|p,k|{prev.insert(k.to_owned(),p.clone());Ok(())})?;
 secrets(remote,|p,id|{
 let old=prev.get(id).unwrap_or(&V::Null);
 p["encryptedApiKey"]=if let Some(plain)=keys[id].as_str(){json!(crypto::seal(plain)?)}else{old["encryptedApiKey"].clone()};
 if p.get("extraHeaders").is_some(){let h=&keys[format!("headers:{id}")];p["extraHeaders"]=if h.is_object(){h.clone()}else if old["extraHeaders"].is_object(){old["extraHeaders"].clone()}else{json!({})}}
 Ok(())})
}
#[cfg(test)]
mod crimson_update_prefs_tests{
 use crate::*;
 const UPDATE_KEYS:[&str;4]=["autoCheckAppUpdates","ignoredUpdateVersion","lastUpdateCheckAt","lastNotifiedUpdateVersion"];
 #[test] fn update_fields_are_local_and_defaults_are_private(){
  assert_eq!(&db::prefs::LOCAL[..4],&["syncDeviceId","syncDeviceName","syncServerEnabled","syncPort"]);
  for k in UPDATE_KEYS{assert!(db::prefs::LOCAL.contains(&k),"{k} 应为本机字段")}
  let d=json!(models::PreferencesState::default());
  assert_eq!(d["autoCheckAppUpdates"],json!(false));assert_eq!(d["ignoredUpdateVersion"],json!(""));assert_eq!(d["lastUpdateCheckAt"],json!(0));assert_eq!(d["lastNotifiedUpdateVersion"],json!(""));
  let old:models::PreferencesState=serde_json::from_value(json!({"theme":2})).unwrap();
  assert!(!old.auto_check_app_updates);assert_eq!(old.last_update_check_at,0);
  let view=db::prefs::portable_view(&json!({"theme":1,"autoCheckAppUpdates":true,"lastUpdateCheckAt":99}));
  assert!(view.get("autoCheckAppUpdates").is_none()&&view.get("lastUpdateCheckAt").is_none());assert_eq!(view["theme"],json!(1));
 }
 #[test] fn backup_export_and_restore_isolate_update_fields(){
  let dir=tempfile::tempdir().unwrap();
  let store=db::Store::new(dir.path().join("a")).unwrap();
  store.edit(|d|{d["prefs"]["autoCheckAppUpdates"]=json!(true);d["prefs"]["ignoredUpdateVersion"]=json!("1.4.0");d["prefs"]["lastUpdateCheckAt"]=json!(123456);d["prefs"]["lastNotifiedUpdateVersion"]=json!("1.4.0");d["prefs"]["theme"]=json!(3);Ok(())}).unwrap();
  let zip=db::backup::export(&store,false).unwrap();
  let files=db::backup::unpack(&zip).unwrap();
  let exported:V=serde_json::from_slice(&files["preferences.json"]).unwrap();
  for k in UPDATE_KEYS{assert!(exported.get(k).is_none(),"备份不应包含 {k}")}
  assert_eq!(exported["theme"],json!(3));
  let other=db::Store::new(dir.path().join("b")).unwrap();
  other.edit(|d|{d["prefs"]["ignoredUpdateVersion"]=json!("9.9.9");d["prefs"]["lastUpdateCheckAt"]=json!(42);Ok(())}).unwrap();
  db::backup::restore(&other,&zip).unwrap();
  let p=other.data()["prefs"].clone();
  assert_eq!(p["ignoredUpdateVersion"],json!("9.9.9"));assert_eq!(p["lastUpdateCheckAt"],json!(42));assert_eq!(p["autoCheckAppUpdates"],json!(false));
  assert_eq!(p["theme"],json!(3));
 }
}
