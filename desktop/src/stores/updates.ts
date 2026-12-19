import {reactive} from 'vue'
import {call,toast,type Row} from '../api/tauri'
export interface UpdateInfo{currentVersion:string;latestVersion:string;available:boolean;ignored:boolean;prompt:boolean;manual:boolean;skipped:boolean;portable:boolean;notes:string;publishedAt:string;releaseUrl:string;assetName:string;assetSize:number;hasChecksums:boolean;autoCheckAppUpdates:boolean}
export const updates=reactive({info:null as UpdateInfo|null,open:false,checking:false,busy:false,phase:'idle' as 'idle'|'downloading'|'verifying'|'verified'|'launched'|'failed',progress:0,received:0,error:'',message:''})
export const hasUpdate=()=>!!updates.info?.available&&!updates.info?.ignored
export async function checkForUpdates(manual:boolean):Promise<UpdateInfo|null>{
 if(updates.checking)return updates.info
 updates.checking=true
 try{
  const r=await call<UpdateInfo>('update.check',{manual},!manual)
  if(r.skipped)return null
  updates.info=r
  if(manual)updates.message=r.available?(r.ignored?'发现新版本 '+r.latestVersion+'（此前已忽略）':'发现新版本 '+r.latestVersion):'当前已是最新版本 '+r.currentVersion
  return r
 }catch(e){if(manual)updates.message='检查更新失败：'+(typeof e==='string'?e:'请检查网络连接');return null}
 finally{updates.checking=false}
}
export async function downloadAndInstall(){
 if(updates.busy)return
 updates.busy=true;updates.phase='downloading';updates.progress=0;updates.error=''
 try{
  await call('update.download')
  updates.phase='verified'
  const r=await call<Row>('update.install')
  updates.phase='launched'
  toast(r.portable?'已定位便携版更新包，请解压覆盖':'已启动安装向导')
 }catch(e){updates.phase='failed';updates.error=typeof e==='string'?e:'操作未完成'}
 finally{updates.busy=false}
}
export async function ignoreVersion(){const v=updates.info?.latestVersion;if(!v)return;await call('lib.prefs',{patch:{ignoredUpdateVersion:v}});if(updates.info)updates.info={...updates.info,ignored:true,prompt:false};toast('已忽略版本 '+v)}
