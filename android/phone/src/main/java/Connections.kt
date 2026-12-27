package org.moqui.mrfinance

import com.google.gson.JsonObject
import java.time.LocalDate

// Legacy primary IDs stay intact. Additional Items use a permanent, local namespace.
internal data class Connection(val key:String,val name:String,val prefix:String){
    fun owns(id:String?)=if(prefix.isEmpty())id?.startsWith("@bank/")!=true else id?.startsWith(prefix)==true
    fun rows(snapshot:Dashboard?)=snapshot?.rows.orEmpty().filter{owns(it.id)}
    fun accounts(snapshot:Dashboard?)=snapshot?.accounts.orEmpty().filter{owns(it.id)}
}
internal class Connections(private val state:JsonObject,private val book:String){
    private val additional=state.keySet().filter{it.startsWith("$book/")}.sorted()
    val all=listOf(Connection(book,"Primary",""))+additional.map{
        Connection(it,state.get("name:$it")?.asString?:"Other bank","@bank/$it/")
    }
    fun refresh(api:Plaid,now:Long,previous:Dashboard?):Dashboard{
        val accounts=mutableListOf<Account>()
        val rows=mutableListOf<Entry>()
        val stale=mutableListOf<String>()
        val dates=mutableMapOf<String,Long>()
        var success=false
        for(bank in all){
            val old=previous?.copy(accounts=bank.accounts(previous),rows=bank.rows(previous))
            try {
                val current=api.accounts(bank.key).map{a->
                    require(a.id.isNotBlank() && !a.id.startsWith("@bank/"))
                    if(bank.prefix.isEmpty())a else a.copy(id=bank.prefix+a.id,title=bank.name+" · "+a.title)
                }
                check(current.map{it.id}.distinct().size==current.size)
                val transactions=api.sync(bank.key,current,old,book,bank.prefix)
                accounts.addAll(current)
                rows.addAll(transactions)
                dates[bank.key]=now
                success=true
            }catch(e:Exception){
                if(all.size==1)throw e
                accounts.addAll(old?.accounts.orEmpty())
                rows.addAll(old?.rows.orEmpty())
                val last=previous?.updated?.get(bank.key)?:if(old?.accounts?.isNotEmpty()==true)previous.savedAt else null
                if(last!=null)dates[bank.key]=last
                stale.add(bank.name+if(last==null)" · No data yet" else " · Last updated "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last)))
            }
        }
        return Dashboard(if(success)now else previous?.savedAt?:now,accounts,rows.sortedByDescending{it.at},
            updated=dates,stale=stale)
    }
    fun disconnect(api:Plaid,key:String){
        val bank=all.single{it.key==key}
        if(key==book){
            check(all.size==1)
            api.remove(book)
            return
        }
        val previous=Dashboard.read(state,book)
        val ledger=Ledger.read(state,book)
        api.remove(key)
        state.remove("name:$key")
        ledger.edits.keys.removeAll{bank.owns(it)}
        ledger.holdings.entries.removeAll{bank.owns(it.value.account)}
        ledger.goals.entries.removeAll{bank.owns(it.value.account)}
        ledger.save(state,book)
        previous?.copy(accounts=previous.accounts.filterNot{bank.owns(it.id)},rows=previous.rows.filterNot{bank.owns(it.id)},
            updated=previous.updated.orEmpty()-key,stale=previous.stale.orEmpty().filterNot{it.startsWith(bank.name+" · ")})
            ?.save(state,book)
    }
}
internal data class Match(val first:Entry,val second:Entry,val transfer:Boolean){
    val key=listOf(first.id!!,second.id!!).sorted().joinToString("|"){it.length.toString()+":"+it}
}
internal fun Ledger.matches(rows:List<Entry>,currency:String):List<Match>{
    val seen=mutableMapOf<Pair<String,LocalDate>,MutableList<Entry>>()
    val result=mutableListOf<Match>()
    for(r in rows){
        if(r.status!="Posted" || r.id==null || r.accountId==null || choice(r)?.excluded==true || !r.amount.endsWith(" $currency"))continue
        val amount=r.amount.substringBefore(' ').toBigDecimalOrNull()?.stripTrailingZeros()?:continue
        if(amount.signum()==0)continue
        val date=runCatching{LocalDate.parse(r.at)}.getOrNull()?:continue
        val magnitude=amount.abs().toPlainString()
        for(offset in -3L..3L){
            for(other in seen[magnitude to date.plusDays(offset)].orEmpty()){
                val transfer=(amount.signum()<0)!=other.amount.startsWith("-")
                if(transfer){
                    if(r.accountId==other.accountId)continue
                }else if(offset!=0L || r.name.isBlank() || !r.name.equals(other.name,true))continue
                val pair=Match(other,r,transfer)
                if(pair.key !in dismissed)result.add(pair)
                if(result.size==40)return result
            }
        }
        seen.getOrPut(magnitude to date){mutableListOf()}.add(r)
    }
    return result
}
