package org.moqui.mrfinance

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal data class Goal(val name:String,val currency:String,val target:BigDecimal,val saved:BigDecimal,
    val due:String,val account:String?,val debt:Boolean){
    fun progress(accounts:List<Account>):BigDecimal? {
        if(account==null)return saved
        val balance=accounts.singleOrNull{it.id==account && it.balance.endsWith(" $currency")}
            ?.balance?.substringBefore(" ")?.toBigDecimalOrNull()?:return null
        return if(debt)(target-balance).coerceIn(BigDecimal.ZERO,target) else balance.max(BigDecimal.ZERO)
    }
    fun monthly(current:BigDecimal,now:YearMonth):BigDecimal {
        val months=ChronoUnit.MONTHS.between(now,YearMonth.parse(due)).plus(1).coerceAtLeast(1)
        return (target-current).max(BigDecimal.ZERO).divide(months.toBigDecimal(),2,RoundingMode.CEILING)
    }
}
internal data class Position(val name:String,val currency:String,val units:BigDecimal,val value:BigDecimal,
    val cost:BigDecimal?,val account:String?,val date:String)
internal data class Bill(val name:String,val currency:String,val amount:BigDecimal,val first:String,val interval:Int){
    fun dates(month:YearMonth):List<LocalDate>{
        val start=LocalDate.parse(first)
        val offset=ChronoUnit.MONTHS.between(YearMonth.from(start),month)
        if(offset<0)return emptyList()
        if(interval==0)return listOf(start.plusMonths(offset))
        if(interval==365)return if(offset%12L==0L)listOf(start.plusMonths(offset)) else emptyList()
        require(interval==7 || interval==14)
        val days=ChronoUnit.DAYS.between(start,month.atDay(1)).coerceAtLeast(0)
        val next=start.plusDays((days+interval-1)/interval*interval)
        return generateSequence(next){it.plusDays(interval.toLong())}.takeWhile{it<=month.atEndOfMonth()}.toList()
    }
}
internal data class Report(val totals:Summary,val byMerchant:Map<String,BigDecimal>,
    val byAccount:Map<String,BigDecimal>,val trend:List<Pair<YearMonth,BigDecimal>>)
internal fun Ledger.report(rows:List<Entry>,from:YearMonth,to:YearMonth,currency:String,query:String):Report{
    require(from<=to && ChronoUnit.MONTHS.between(from,to)<120)
    val totals=Summary()
    val merchants=mutableMapOf<String,BigDecimal>()
    val accounts=mutableMapOf<String,BigDecimal>()
    val months=rows.filter{r->
        val choice=choice(r)
        r.status=="Posted" && r.amount.endsWith(" $currency") && choice?.excluded!=true &&
            listOfNotNull(r.name,r.account,choice?.category?:"Uncategorized",choice?.split,choice?.note).any{it.contains(query,true)}
    }.groupBy{it.at.take(7)}
    val trend=generateSequence(from){it.plusMonths(1)}.takeWhile{it<=to}.map{m->
        val items=months[m.toString()].orEmpty()
        val s=calculate(items,m,currency)
        totals.income+=s.income
        s.spending.forEach{(k,v)->totals.add(k,v)}
        items.forEach{r->
            val n=r.amount.substringBefore(" ").toBigDecimalOrNull()?:return@forEach
            if(n.signum()>0 && (choice(r)?.category?:"Income")=="Income")return@forEach
            merchants[r.name]=(merchants[r.name]?:BigDecimal.ZERO)-n
            accounts[r.account]=(accounts[r.account]?:BigDecimal.ZERO)-n
        }
        m to (s.income-s.spent)
    }.toList()
    return Report(totals,merchants,accounts,trend)
}

internal data class ManualAsset(val name:String,val currency:String,val debt:Boolean,val values:Map<String,BigDecimal>){
    fun at(month:YearMonth):BigDecimal?{
        val last=values.keys.filter{it<=month.toString()}.maxOrNull()?:return null
        val amount=values.getValue(last)
        return if(debt)-amount else amount
    }
}
internal fun Ledger.adjustment(currency:String,month:YearMonth)=assets.values.filter{it.currency==currency}
    .sumOf{it.at(month)?:BigDecimal.ZERO}

internal fun Ledger.carry(rows:List<Entry>,month:YearMonth,currency:String):Map<String,BigDecimal>{
    val plan=plans["$month $currency"]?:return emptyMap()
    if(!plan.rollover)return emptyMap()
    val grouped=rows.groupBy{it.at.take(7)}
    val result=mutableMapOf<String,BigDecimal>()
    val active=plan.limits.keys.toMutableSet()
    var m=month
    while(active.isNotEmpty()){
        m=m.minusMonths(1)
        val previous=plans["$m $currency"]?:break
        active.retainAll(previous.limits.keys)
        val summary=calculate(grouped[m.toString()].orEmpty(),m,currency)
        for(k in active)result[k]=(result[k]?:BigDecimal.ZERO)+previous.limits.getValue(k)-(summary.spending[k]?:BigDecimal.ZERO)
        if(!previous.rollover)break
    }
    return result
}
