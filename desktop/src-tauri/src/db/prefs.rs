use crate::*;

pub const LOCAL:[&str;7]=["syncDeviceId","syncDeviceName","syncServerEnabled","syncPort","ready","notificationAsked","ctrlEnter"];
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
