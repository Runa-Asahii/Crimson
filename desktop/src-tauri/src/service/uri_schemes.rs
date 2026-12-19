use crate::*;

fn resource(store:&db::Store,path:&str,ext:bool)->Result<(String,Vec<u8>)>{
 let raw=percent_encoding::percent_decode_str(path.trim_start_matches('/')).decode_utf8()?;
 let p=db::media::safe_entry(&raw)?;
 if !ext&&p=="__card__.html"{return Ok(("text/html;charset=utf-8".into(),include_bytes!("host/card.html").to_vec()))}
 if ext{
 if p=="__host__.html"||p.starts_with("__settings__/")&&p.ends_with(".html"){return Ok(("text/html;charset=utf-8".into(),include_bytes!("host/host.html").to_vec()))}
 if !p.starts_with("extensions/"){let name=p.to_lowercase();let k=name.rsplit('/').next().unwrap();
 let src=match k{"extensions.js"=>include_str!("host/extensions.js"),
"script.js"=>include_str!("host/script.js"),
"slashcommandparser.js"=>include_str!("host/parser.js"),
"slashcommandargument.js"=>include_str!("host/argument.js"),
"slashcommandnamedargument.js"=>include_str!("host/argument.js"),
"slashcommandenumvalue.js"=>include_str!("host/enum.js"),
"slashcommand.js"=>include_str!("host/command.js"),
"popup.js"=>include_str!("host/popup.js"),
"utils.js"=>include_str!("host/utils.js"),
"i18n.js"=>include_str!("host/i18n.js"),
"power-user.js"=>include_str!("host/power-user.js"),
"world-info.js"=>include_str!("host/world-info.js"),
 _ if p.ends_with(".js")=>include_str!("host/fallback.js"),_=>bail!("资源不存在")};return Ok(("application/javascript".into(),src.as_bytes().to_vec()))}}
 let (id,rel)=p.strip_prefix("extensions/").unwrap_or(p).split_once('/').context("资源路径")?;
 if !ext&&rel=="avatar"{
  let ap=store.read(|d|s(&engine::find(d,"cards",&json!(id))["avatarPath"]).to_owned());
  ensure!(!ap.is_empty(),"无角色头像");
  let bytes=db::media::read_owned(&store.root,&ap)?;
  let mime=mime_guess::from_path(&ap).first_or_octet_stream().to_string();
  return Ok((mime,bytes));
 }
 let dir=db::media::inside(&store.root,&format!("{}/{id}",if ext{"extensions"}else{"assets"}))?;
 let path=db::media::inside(&dir,rel)?;
 let mime=mime_guess::from_path(&path).first_or_octet_stream().to_string();
 ensure!(ext||mime.starts_with("image/")||mime.starts_with("audio/")||mime.starts_with("video/")||mime.starts_with("font/")||mime.contains("javascript")||mime=="text/css");
 Ok((mime,db::media::read_owned(&store.root,&path.to_string_lossy())?))
}
pub fn serve(store:&db::Store,path:&str,ext:bool)->tauri::http::Response<Vec<u8>>{
 let mut builder=tauri::http::Response::builder().header("Access-Control-Allow-Origin","*").header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff");
 let allow_cdn=store.read(|d|b(&d["prefs"]["allowFrontendExternalCdn"]));
 let csp=if ext{
  if allow_cdn{
   "default-src 'none'; script-src http://barroute-ext.localhost https: 'unsafe-inline' 'unsafe-eval'; style-src http://barroute-ext.localhost https: 'unsafe-inline'; img-src http://barroute-ext.localhost https: data: blob:; connect-src http://barroute-ext.localhost; font-src http://barroute-ext.localhost https: data:; form-action 'none'; base-uri 'none'; frame-src 'none'"
  }else{
   "default-src 'none'; script-src http://barroute-ext.localhost 'unsafe-inline' 'unsafe-eval'; style-src http://barroute-ext.localhost 'unsafe-inline'; img-src http://barroute-ext.localhost data: blob:; connect-src http://barroute-ext.localhost; font-src http://barroute-ext.localhost data:; form-action 'none'; base-uri 'none'; frame-src 'none'"
  }
 }else{
  if allow_cdn{
   "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' http://barroute-card.localhost data: blob: https:; style-src 'unsafe-inline' http://barroute-card.localhost data: blob: https:; font-src http://barroute-card.localhost data: blob: https:; img-src http://barroute-card.localhost data: blob: https:; media-src data: blob: http://barroute-card.localhost; connect-src http://barroute-card.localhost; form-action 'none'; base-uri http://barroute-card.localhost; frame-src 'none'"
  }else{
   "default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval' http://barroute-card.localhost data: blob:; style-src 'unsafe-inline' http://barroute-card.localhost data: blob:; font-src http://barroute-card.localhost data: blob:; img-src http://barroute-card.localhost data: blob:; media-src data: blob: http://barroute-card.localhost; connect-src http://barroute-card.localhost; form-action 'none'; base-uri http://barroute-card.localhost; frame-src 'none'"
  }
 };
 builder=builder.header("Content-Security-Policy",csp);
 match resource(store,path,ext){Ok((mime,data))=>builder.header("Content-Type",mime).body(data),Err(_)=>builder.status(404).body(vec![])}.unwrap_or_else(|_|tauri::http::Response::new(vec![]))
}
