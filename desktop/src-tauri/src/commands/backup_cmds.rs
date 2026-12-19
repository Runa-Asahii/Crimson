use crate::*;
pub fn command(store:&db::Store,op:&str,v:&V)->Result<V>{let path=s(&v["path"]);ensure!(path.to_lowercase().ends_with(".zip"));match op{"backup.export"=>fs::write(path,db::backup::export(store,b(&v["keys"]))?)?,"backup.restore"=>{ensure!(Path::new(path).metadata()?.len()<=768*1024*1024,"备份文件超过 768MB 上限");db::backup::restore(store,&fs::read(path)?)?},_=>bail!("未知操作")} Ok(V::Null)}
