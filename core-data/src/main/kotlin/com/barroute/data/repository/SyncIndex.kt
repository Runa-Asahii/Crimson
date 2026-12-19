package com.barroute.data.repository

import com.barroute.engine.model.*
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

import com.barroute.data.db.*
import com.barroute.network.sync.*
import com.barroute.network.sync.SyncCryptoEnvelope as C
import com.barroute.data.prefs.PreferencesState

data class LocalMutationEvent(val tables:Set<String>,val at:Long)
internal val tables=mapOf("characters" to "cards",
"character_collections" to "collections",
"chats" to "chats",
"message_nodes" to "nodes",
"branch_bookmarks" to "bookmarks",
"connection_profiles" to "profiles",
"prompt_presets" to "presets",
"lorebooks" to "books",
"regex_scripts" to "scripts",
"personas" to "personas",
"quick_replies" to "replies",
"chat_variables" to "variables",
"memory_entries" to "memories",
"config_snapshots" to "snapshots")
internal fun JsonObject.identity()=str("id").ifBlank{str("chatId")+":"+str("key")}
internal fun SyncDao.snapshot():MutableMap<String,MutableMap<String,Stamp>>{
    val out=mutableMapOf<String,MutableMap<String,Stamp>>()
    meta().forEach{out.getOrPut(it.tableName){mutableMapOf()}[it.entityId]=Stamp(it.entityId,it.updatedAt,hash=it.contentHash)}
    dead().forEach{out.getOrPut(it.tableName){mutableMapOf()}[it.entityId]=Stamp(it.entityId,it.deletedAt,it.deletedAt,"~")}
    return out
}
private fun sorted(v:JsonElement):JsonElement=when(v){
    is JsonArray->JsonArray(v.map(::sorted))
    is JsonObject->JsonObject(v.toSortedMap().mapValues{sorted(it.value)})
    else->v
}
internal fun canonicalHash(v:JsonElement):String=C.sha(sorted(v).toString().toByteArray())
internal fun SyncDao.track(old:Library?,next:Library,origin:String):Set<String>{
    val ts=now()
    expire(ts-90L*86400000)
    val meta=snapshot()
    val changed=mutableSetOf<String>()
    val updates=mutableListOf<SyncMetaRow>()
    val deaths=mutableListOf<SyncTombstoneRow>()
    fun <T> diff(table:String,a:List<T>?,z:List<T>,id:(T)->String,serialize:(T)->JsonObject){
        if(a===z||a==z)return
        val before=a.orEmpty().associateBy(id)
        val rows=z.associateBy(id)
        for(key in before.keys-rows.keys){
            val t=maxOf(ts,(meta[table]?.get(key)?.updatedAt?:0)+1)
            unmark(table,key);deaths+=SyncTombstoneRow(table,key,t,origin);changed+=table
        }
        for((key,row)in rows){
            val prev=meta[table]?.get(key)
            if(a==null&&prev!=null||before[key]==row)continue
            val obj=serialize(row)
            val time=if(a==null)obj.lng("updatedAt").takeIf{it>0}?:ts else maxOf(ts,(prev?.updatedAt?:0)+1)
            if(prev!=null&&prev.deletedAt>0)revive(table,key)
            updates+=SyncMetaRow(table,key,time,canonicalHash(obj))
            changed+=table
        }
    }
    diff("characters",old?.cards,next.cards,{it.id}){elem(it).jsonObject}
    diff("character_collections",old?.collections,next.collections,{it.id}){elem(it).jsonObject}
    diff("chats",old?.chats,next.chats,{it.id}){elem(it).jsonObject}
    diff("message_nodes",old?.nodes,next.nodes,{it.id}){elem(it).jsonObject}
    diff("branch_bookmarks",old?.bookmarks,next.bookmarks,{it.id}){elem(it).jsonObject}
    diff("connection_profiles",old?.profiles,next.profiles,{it.id}){elem(it).jsonObject}
    diff("prompt_presets",old?.presets,next.presets,{it.id}){elem(it).jsonObject}
    diff("lorebooks",old?.books,next.books,{it.id}){elem(it).jsonObject}
    diff("regex_scripts",old?.scripts,next.scripts,{it.id}){elem(it).jsonObject}
    diff("personas",old?.personas,next.personas,{it.id}){elem(it).jsonObject}
    diff("quick_replies",old?.replies,next.replies,{it.id}){elem(it).jsonObject}
    diff("chat_variables",old?.variables,next.variables,{it.chatId+":"+it.key}){elem(it).jsonObject}
    diff("memory_entries",old?.memories,next.memories,{it.id}){elem(it).jsonObject}
    diff("config_snapshots",old?.snapshots,next.snapshots,{it.id}){elem(it).jsonObject}
    putMeta(updates);putDead(deaths)
    return changed
}
internal fun SyncDao.reconcileMeta(normalized:Library){
    val live=mapOf(
        "characters" to normalized.cards.mapTo(mutableSetOf()){it.id},
        "character_collections" to normalized.collections.mapTo(mutableSetOf()){it.id},
        "chats" to normalized.chats.mapTo(mutableSetOf()){it.id},
        "message_nodes" to normalized.nodes.mapTo(mutableSetOf()){it.id},
        "branch_bookmarks" to normalized.bookmarks.mapTo(mutableSetOf()){it.id},
        "connection_profiles" to normalized.profiles.mapTo(mutableSetOf()){it.id},
        "prompt_presets" to normalized.presets.mapTo(mutableSetOf()){it.id},
        "lorebooks" to normalized.books.mapTo(mutableSetOf()){it.id},
        "regex_scripts" to normalized.scripts.mapTo(mutableSetOf()){it.id},
        "personas" to normalized.personas.mapTo(mutableSetOf()){it.id},
        "quick_replies" to normalized.replies.mapTo(mutableSetOf()){it.id},
        "chat_variables" to normalized.variables.mapTo(mutableSetOf()){it.chatId+":"+it.key},
        "memory_entries" to normalized.memories.mapTo(mutableSetOf()){it.id},
        "config_snapshots" to normalized.snapshots.mapTo(mutableSetOf()){it.id},
    )
    for(row in meta()){
        val ids=live[row.tableName]?:continue
        if(row.entityId !in ids)unmark(row.tableName,row.entityId)
    }
}
internal fun SyncDao.importMeta(m:Meta){
    clearMeta();clearDead()
    m.forEach{(t,stamps)->
        putMeta(stamps.values.filter{it.deletedAt==0L}.map{SyncMetaRow(t,it.id,it.updatedAt,it.hash)})
        putDead(stamps.values.filter{it.deletedAt>0}.map{SyncTombstoneRow(t,it.id,it.deletedAt,"remote")})
    }
    expire(now()-90L*86400000)
}
internal val localFields=setOf("syncDeviceId","syncDeviceName","syncPort","syncServerEnabled","ready","notificationAsked","ctrlEnter","autoCheckAppUpdates","ignoredUpdateVersion","lastUpdateCheckAt","lastNotifiedUpdateVersion")
internal fun SyncDao.preference(p:PreferencesState):Boolean{
    val hash=canonicalHash(JsonObject(elem(p).jsonObject-localFields))
    val prev=meta().firstOrNull{it.tableName=="preferences"}
    if(prev!=null&&prev.contentHash==hash)return false
    putMeta(listOf(SyncMetaRow("preferences","prefs",maxOf(now(),(prev?.updatedAt?:0)+1),hash)))
    return true
}
