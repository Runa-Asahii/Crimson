use bar_route::{db::{self,Store,backup},sync::{Sync,client,server},*};
use serde_json::json;
use std::{io::{self,BufRead,Write},fs};
use anyhow::{Result,ensure};
#[tokio::main]
async fn main()->Result<()>{
 let root=tempfile::tempdir()?;
 let store=Store::new(root.path().to_owned())?;
 let sync=Sync::new(store.clone());
 let port=std::net::TcpListener::bind("127.0.0.1:0")?.local_addr()?.port();
 store.edit(|d|{d["prefs"]["syncPort"]=json!(port);Ok(())})?;
 let srv=tokio::spawn(server::serve(sync.clone(),port));
 tokio::time::sleep(std::time::Duration::from_millis(120)).await;ensure!(!srv.is_finished());
 println!("{port} {}",sync.code());io::stdout().flush()?;
 for line in io::stdin().lock().lines(){
 let cmd=line?;let mut words=cmd.split(' ');match words.next().unwrap_or(""){
 "zip"=>{let dir=std::path::Path::new(&cmd[4..]);backup::restore(&store,&fs::read(dir.join("in.zip"))?)?;
 let d=store.data();ensure!(d["cards"][0]["name"]=="凌夜"&&list(&d["scripts"]).len()>0&&list(&d["books"]).len()>0&&d["prefs"]["installedExtensions"][0]["id"]=="bridge");
 ensure!(fs::read(s(&d["prefs"]["globalBgPath"]))?.len()>0&&fs::read(store.root.join("extensions/bridge/index.js"))?.len()>2621440);
 store.edit(|d|{d["cards"][0]["name"]=json!("回程");Ok(())})?;fs::write(dir.join("out.zip"),backup::export(&store,false)?)?;},
 "pair"=>{client::pair(&sync,words.next().unwrap(),words.next().unwrap()).await?;},
 "sync"=>{let p=store.peers()?.remove(0);client::Link::new(&sync,&p)?.run(words.next().unwrap(),false).await?;},
 "watch"=>{let mut p=store.peers()?.remove(0);p.auto_sync_enabled=true;store.pair(&p)?;let a=sync.clone();tokio::spawn(async move{client::Link::new(&a,&p)?.watch().await});},
 "busy"=>store.generating.store(words.next()==Some("yes"),std::sync::atomic::Ordering::SeqCst),
 "check"=>{ensure!(store.data()["cards"][0]["name"]==cmd[6..]);},
 "name"=>{store.edit(|d|{d["cards"][0]["name"]=json!(cmd[5..]);Ok(())})?;},
 "has"=>{println!("{}",store.data()["cards"][0]["name"]==cmd[4..]);io::stdout().flush()?;continue},
 "large"=>{let d=store.data();ensure!(s(&d["cards"][0]["description"]).len()>2621440&&fs::metadata(store.root.join("extensions/bridge/index.js"))?.len()>2621440);},
 "clear"=>{store.edit(|d|{d["cards"]=json!([]);d["prefs"]["installedExtensions"]=json!([]);Ok(())})?;},
 "add"=>{store.edit(|d|db::put(d,"collections",json!({"id":"from-win","name":"集合","sortOrder":0})))?;},
 "quit"=>break,_=>anyhow::bail!("bad command")}
 println!("ok");io::stdout().flush()?;
 }Ok(())
}
