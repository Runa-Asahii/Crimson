package com.barroute.data.repository

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import java.io.File
import com.barroute.network.sync.*
import com.barroute.network.sync.SyncCryptoEnvelope as C
import com.barroute.data.db.*
import com.barroute.data.prefs.PreferencesState

private val PATH_FIELDS = setOf("avatarPath","chatBackgroundPath","fontPath","globalBgPath","imagePaths","localDir","localPath")
private val SKIP_MAP_FIELDS = setOf("translations","loreState","extraHeaders","greetingTitles")

private fun PairedDeviceRow.peer()=Peer(deviceId,deviceName,platform,lastHost,lastPort,autoSyncEnabled,syncIncludeKeys,syncIncludePrefs,lastSyncAt,pairedAt)
private fun mapPaths(v:JsonElement,k:String="",map:(String,String)->String?):JsonElement=when(v){
    is JsonArray->if(k=="imagePaths"){
        JsonArray(v.mapNotNull{el->
            if(el is JsonPrimitive&&el.isString&&el.content.isNotBlank()) map(k,el.content)?.let(::JsonPrimitive) else null
        })
    }else JsonArray(v.map{mapPaths(it,k,map)})
    is JsonObject->JsonObject(v.mapValues{(field,x)->if(field in SKIP_MAP_FIELDS)x else mapPaths(x,field,map)})
    is JsonPrimitive->if(v.isString&&v.content.isNotBlank()&&k in PATH_FIELDS){
        map(k,v.content)?.let(::JsonPrimitive)?:JsonNull
    }else v
}
class SyncRepository(val repo:Repository,val busy:()->Boolean):SyncStorage{
    val dao=repo.db.syncDao()
    val peers=dao.observe().map{it.map{p->p.peer()}}
    private val appVersion:String by lazy{
        runCatching{
            repo.context.packageManager.getPackageInfo(repo.context.packageName,0).versionName.orEmpty()
        }.getOrDefault("").ifBlank{"1.0.0"}
    }
    @Volatile var config=PreferencesState.freshDefault()
    override fun hello()=buildJsonObject{
        put("deviceId",config.syncDeviceId);put("deviceName",config.syncDeviceName.take(48));put("httpPort",config.syncPort)
        put("platform","android");put("appVersion",appVersion);put("proto",PROTO)
    }
    override fun generating()=busy()
    override suspend fun paired(id:String)=withContext(Dispatchers.IO){
        val p=dao.peers().firstOrNull{it.deviceId==id}?:error("设备未配对")
        PeerKey(p.peer(),C.bytes(requireNotNull(repo.crypto.decrypt(p.encryptedSecret))))
    }
    override suspend fun add(peer:PeerKey){
        with(peer.peer){dao.save(PairedDeviceRow(deviceId,deviceName,platform,lastHost,lastPort,requireNotNull(repo.crypto.encrypt(C.encode64(peer.key))),autoSyncEnabled,syncIncludeKeys,syncIncludePrefs,lastSyncAt,pairedAt))}
    }
    override suspend fun synced(peer:Peer,ts:Long)=dao.synced(peer.deviceId,ts)
    @OptIn(FlowPreview::class)
    override val changes=repo.mutations.debounce(500).map{e->
        while(busy())delay(100)
        buildJsonObject{put("type","delta");put("originDeviceId",config.syncDeviceId);put("tables",elem(e.tables));put("maxUpdatedAt",e.at)}
    }
    private val root=repo.root.canonicalFile
    private fun target(rel:String,prefs:Boolean=true):File{
        require(rel.startsWith("media/")||rel.startsWith("assets/")||(prefs&&rel.startsWith("extensions/")))
        require(rel.none{it in "\\:\u0000"}&&rel.split('/').none{it in listOf("",".","..")})
        val f=File(root,rel)
        require(f==f.canonicalFile&&f.path.startsWith(root.path+File.separator))
        return f
    }
    private fun portable(v:JsonObject,files:MutableMap<String,File>):JsonObject=mapPaths(v){field,path->
        val f=runCatching{File(path).canonicalFile}.getOrNull()?:return@mapPaths null
        if(!f.path.startsWith(root.path+File.separator))return@mapPaths null
        val rel=f.relativeTo(root).invariantSeparatorsPath
        val key=when{
            field=="localDir"->"extensions/"+f.name
            rel.startsWith("characters/")->"assets/"+rel.removePrefix("characters/")
            rel.startsWith("restored/")->rel.split('/',limit=3).last()
            else->rel
        }
        if(runCatching{target(key)}.isFailure)return@mapPaths null
        if(field=="localDir"){
            if(!f.isDirectory)return@mapPaths null
            f.walkTopDown().filter{it.isFile&&it==it.canonicalFile}.forEach{child->
                val sub=key+"/"+child.relativeTo(f).invariantSeparatorsPath
                if(runCatching{target(sub)}.isSuccess)files[sub]=child
            }
            key
        }else{
            if(!f.isFile)return@mapPaths null
            files[key]=f
            key
        }
    }.jsonObject
    private suspend fun bundle(prefs:Boolean):JsonObject{
        val cfg=repo.prefs.flow.first()
        return elem(repo.current).jsonObject.patch{if(prefs)put("prefs",elem(cfg))}
    }
    private suspend fun files(peer:Peer)=mutableMapOf<String,File>().apply{portable(bundle(peer.syncIncludePrefs),this)}
    override suspend fun file(peer:Peer,rel:String)=withContext(Dispatchers.IO){
        target(rel,peer.syncIncludePrefs)
        val f=files(peer).getValue(rel);require(f.length()<=FILE_LIMIT);f.readBytes()
    }
    override suspend fun write(peer:Peer,rel:String,data:ByteArray)=withContext(Dispatchers.IO){
        check(!busy()){"GENERATION_IN_PROGRESS"}
        require(data.size<=FILE_LIMIT)
        val f=target(rel,peer.syncIncludePrefs)
        f.parentFile?.mkdirs()
        val tmp=File(f.parentFile,"."+newId())
        try{tmp.writeBytes(data);check(tmp.renameTo(f))}finally{tmp.delete()}
        Unit
    }
    override suspend fun manifest(peer:Peer,since:Long)=repo.locked{
        val m=dao.snapshot()
        val all=files(peer)
        buildJsonObject{
            put("tables",elem(m.filterKeys{it in tables}.mapValues{it.value.values.filter{v->maxOf(v.updatedAt,v.deletedAt)>=since}}))
            put("prefsMeta",elem(m["preferences"]?.get("prefs").takeIf{peer.syncIncludePrefs}))
            put("files",buildJsonArray{for((rel,f) in all){
                require(f.length()<=FILE_LIMIT)
                add(buildJsonObject{put("relPath",rel);put("size",f.length());put("sha256",C.sha(f))})
            }})
            put("includeKeys",peer.syncIncludeKeys);put("includePrefs",peer.syncIncludePrefs);put("auto",peer.autoSyncEnabled);put("isGenerating",busy())
        }
    }
    private fun secrets(v:JsonObject,f:(String,JsonObject)->JsonObject):JsonObject=v.patch{
        fun rows(o:JsonObject,k:String,prefix:String)=JsonArray(o.listAt(k).map{f(prefix+it.jsonObject.str("id"),it.jsonObject)})
        put("profiles",rows(v,"profiles",""))
        if(v["prefs"] is JsonObject){
            val p=v.mapAt("prefs")
            put("prefs",p.patch{put("imageProfiles",rows(p,"imageProfiles","img:"));put("ttsConfig",f("tts:openai",p.mapAt("ttsConfig")))})
        }
    }
    override suspend fun packet(peer:Peer,req:JsonObject)=repo.locked{
        val prefs=peer.syncIncludePrefs&&req.bool("includePrefs")
        val keys=mutableMapOf<String,JsonElement>()
        val base=portable(bundle(prefs),mutableMapOf())
        val v=secrets(base){id,row->
            if(peer.syncIncludeKeys&&req.bool("includeKeys")){
                repo.crypto.decrypt(row.str("encryptedApiKey").ifBlank{null})?.let{keys[id]=JsonPrimitive(it)}
                row["extraHeaders"]?.let{keys["headers:$id"]=it}
            }
            row.patch{put("encryptedApiKey",JsonNull);if("extraHeaders" in row)put("extraHeaders",JsonObject(emptyMap()))}
        }
        val m=dao.snapshot()
        if(!prefs)m.remove("preferences")
        val entities=buildJsonObject{
            for((t,k) in tables){
                val ids=req.mapAt("entities").strings(t).toSet()
                val filter=req["entities"] is JsonObject
                val emitted=v.listAt(k).filter{!filter||it.jsonObject.identity() in ids}
                val emittedIds=emitted.mapTo(mutableSetOf()){it.jsonObject.identity()}
                put(t,JsonArray(emitted))
                if(filter)m[t]?.keys?.retainAll(ids)
                m[t]?.entries?.removeAll{(_,st)->st.deletedAt==0L&&st.id !in emittedIds}
            }
        }
        buildJsonObject{
            put("entities",entities);put("meta",elem(m));put("keys",JsonObject(keys));put("mode",req.str("mode"))
            put("prefs",if(prefs)JsonObject(v.mapAt("prefs")-localFields) else JsonNull)
        }
    }
    override suspend fun apply(peer:Peer,packet:JsonObject)=repo.locked{
        check(!busy()){"GENERATION_IN_PROGRESS"}
        val full=packet.str("mode")=="REPLACE_REMOTE"
        val local=bundle(true)
        val remote=decode<Meta>(packet.getValue("meta").toString())
        val m=dao.snapshot()
        val keys=if(peer.syncIncludeKeys)packet.mapAt("keys") else JsonObject(emptyMap())
        var count=0
        val incoming=mapPaths(packet.mapAt("entities")){_,p->target(p,prefs=false).path}.jsonObject
        val out=buildJsonObject{
            for((t,k) in tables){
                if(full)require(incoming[t] is JsonArray)
                val rows=local.listAt(k).associateBy{it.jsonObject.identity()}.toMutableMap()
                val stamps=m.getOrPut(t){mutableMapOf()}
                if(full){rows.clear();stamps.clear()}
                val src=incoming.listAt(t).associateBy{it.jsonObject.identity()}
                remote[t]?.forEach{(id,stamp)->
                    require(id==stamp.id)
                    val win=stamp.wins(stamps[id])
                    val old=rows[id]?.jsonObject
                    if(win){stamps[id]=stamp;count++}
                    if(stamp.deletedAt>0){if(win)rows.remove(id)}
                    else{
                        val new=src.getValue(id).jsonObject
                        if(win)rows[id]=new
                        if(k=="chats"&&old!=null){
                            val a=if(win)old else new
                            val z=if(win)new else old
                            val mergedTr=JsonObject(a.mapAt("translations")+z.mapAt("translations"))
                            val mergedRow=z.patch{put("translations",mergedTr)}
                            rows[id]=mergedRow
                            if(mergedTr!=z.mapAt("translations")){
                                val baseTs=stamps[id]?.updatedAt?:0L
                                stamps[id]=Stamp(id,maxOf(now(),baseTs+1),0L,canonicalHash(mergedRow))
                            }
                        }
                    }
                }
                put(k,JsonArray(rows.values.toList()))
            }
            var prefs=local.mapAt("prefs")
            val st=remote["preferences"]?.get("prefs")
            if(peer.syncIncludePrefs&&st!=null&&packet["prefs"] is JsonObject&&(full||st.wins(m["preferences"]?.get("prefs")))){
                val p=mapPaths(packet.mapAt("prefs")){_,s->target(s,prefs=true).path}.jsonObject
                prefs=JsonObject(p+prefs.filterKeys{it in localFields})
                m["preferences"]=mutableMapOf("prefs" to st);count++
            }
            put("prefs",prefs)
        }
        val previous=mutableMapOf<String,JsonObject>()
        secrets(local){id,v->previous[id]=v;v}
        val merged=secrets(out){id,v->v.patch{
            val old=previous[id]
            val key=keys.str(id)
            put("encryptedApiKey",if(key.isNotBlank()&&repo.crypto.decrypt(old?.str("encryptedApiKey"))!=key)elem(repo.crypto.encrypt(key)) else old?.get("encryptedApiKey")?:JsonNull)
            if("extraHeaders" in v)put("extraHeaders",(keys["headers:$id"] as? JsonObject)?:(old?.get("extraHeaders") as? JsonObject)?:JsonObject(emptyMap()))
        }}
        val data=decode<Library>(merged.toString())
        val prefs=decode<PreferencesState>(merged.getValue("prefs").toString())
        check(!busy()){"GENERATION_IN_PROGRESS"}
        require(data.presets.isNotEmpty())
        val groups=data.nodes.filter{it.deletedAt==null}.groupBy{it.chatId}
        repo.applyRemote(data.copy(chats=data.chats.map{ch->
            val nodes=groups[ch.id].orEmpty()
            if(nodes.any{it.id==ch.activeLeafNodeId})ch else ch.copy(activeLeafNodeId=nodes.maxByOrNull{it.updatedAt}?.let{TreeTraversal.latest(nodes,it).id})
        }),m)
        if(prefs!=repo.prefs.flow.first())repo.prefs.remote{prefs}
        count
    }
}
