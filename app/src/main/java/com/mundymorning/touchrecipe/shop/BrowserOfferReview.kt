package com.mundymorning.touchrecipe.shop

import com.mundymorning.touchrecipe.R
import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.*
import java.math.BigDecimal
import java.math.RoundingMode

internal enum class OfferBasis(val label:String) {
    EACH("Per item"), PACK("Per package"), OZ("Per ounce"), LB("Per pound"), G("Per gram"), TOTAL("Total for this plan line")
}

internal data class BrowserOfferDraft(
    val target:String?, val name:String, val brand:String?, val variant:String?, val packageText:String?,
    val cents:Long?, val basis:OfferBasis, val desiredQuantity:BigDecimal?,
    val url:String?, val capturedAt:Long, val conditions:String?, val aisle:String
)

internal data class CaptureRow(val key:String,val label:String,val title:String,val aisle:String,val pack:String?,val storeId:String?)

internal object BrowserOfferReview {
    fun show(a:Activity, selected:String, hints:List<String>, url:String?, groceries:List<CaptureRow>, aisles:List<String>, storeId:String?, save:(BrowserOfferDraft)->Unit): AlertDialog {
        val content=LinearLayout(a).apply { orientation=LinearLayout.VERTICAL;val n=(a.resources.displayMetrics.density*20).toInt();setPadding(n,n/3,n,n/2) }
        val options=listOf("Add new item")+groceries.map { it.title }
        val target=Spinner(a).apply { adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,options);contentDescription="Add or attach" }
        fun label(s:String) { content.addView(TextView(a).apply{text=s;textSize=15f;setPadding(0,10,0,0)}) }
        label("Attach to an existing item, or add a new item")
        content.addView(target)
        fun field(title:String,value:String="",numeric:Boolean=false,single:Boolean=true):EditText {
            label(title)
            return EditText(a).apply {
                hint=title;setText(value);setSingleLine(single)
                if(numeric) inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                content.addView(this)
            }
        }
        val clean=selected.lineSequence().map(String::trim).filter(String::isNotBlank).take(15).toList()
        val guess=BrowserProductText.suggest(selected,hints)
        val same=groceries.indexOfFirst { it.storeId==storeId && it.label.equals(guess.name,true) &&
            it.pack.orEmpty().equals(guess.packageSize,true) }
        if(same>=0) target.setSelection(same+1)
        val name=field("Grocery or product name",guess.name)
        label("Grocery aisle")
        val aisle=Spinner(a).apply {
            adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,aisles)
            contentDescription="Grocery aisle"
            setSelection(aisles.indexOf(groceries.getOrNull(same)?.aisle ?: Names.aisle(Names.key(guess.name))).coerceAtLeast(0))
        }
        content.addView(aisle)
        target.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent:android.widget.AdapterView<*>?, view:android.view.View?, pos:Int, id:Long) {
                val group=groceries.getOrNull(pos-1)?.aisle ?: Names.aisle(Names.key(name.text.toString()))
                aisle.setSelection(aisles.indexOf(group).coerceAtLeast(0))
            }
        }
        val pkg=field("Package size (optional)",guess.packageSize)
        val price=field("Displayed price (optional)",guess.price,true)
        label("Price is for")
        val basis=Spinner(a).apply {
            adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,OfferBasis.entries.map { it.label })
            contentDescription="Price basis"
            setSelection(OfferBasis.PACK.ordinal)
        }
        content.addView(basis)
        val quantity=field("Quantity to buy (optional)","",true)
        label("Blank adds one. Attaching leaves the existing quantity unchanged.")
        val brand=field("Brand (optional)")
        val variant=field("Variant (optional)")
        val conditions=field("Sale, coupon or membership terms (optional)","",false,false)
        if(clean.isNotEmpty()) label("Selected page text: "+clean.joinToString(" · ").take(500))
        val dialog=AlertDialog.Builder(a).setTitle("Review store product")
            .setView(ScrollView(a).apply{addView(content)}).setNegativeButton("Cancel",null)
            .setPositiveButton("Save & keep browsing",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                fun text(e:EditText,max:Int)=e.text.toString().trim().take(max)
                val title=text(name,160)
                val key=groceries.getOrNull(target.selectedItemPosition-1)?.key
                if((title.isBlank() && key==null) || (title.isNotBlank() && !BrowserProductText.validName(title))){
                    name.error="Enter an item name, not a price or page label.";return@setOnClickListener
                }
                val amount=text(price,20)
                val cents=runCatching{BigDecimal(amount).movePointRight(2).setScale(0,RoundingMode.UNNECESSARY).longValueExact()}.getOrNull()
                if(amount.isNotBlank() && (cents==null || cents !in 0L..10_000_000L)){price.error="Enter a price with no more than two decimal places.";return@setOnClickListener}
                val unit=OfferBasis.entries.getOrNull(basis.selectedItemPosition)
                if(cents!=null && unit==null){Toast.makeText(a,"Choose what the displayed price is for.",Toast.LENGTH_LONG).show();return@setOnClickListener}
                val rawQty=text(quantity,20)
                val qty=rawQty.toBigDecimalOrNull()
                if(rawQty.isNotEmpty() && (qty==null || qty<=BigDecimal.ZERO || qty>BigDecimal("100000"))){quantity.error="Enter a positive quantity.";return@setOnClickListener}
                runCatching { save(BrowserOfferDraft(key,title,text(brand,160).ifBlank{null},text(variant,160).ifBlank{null},text(pkg,160).ifBlank{null},cents,unit?:OfferBasis.TOTAL,qty,url,System.currentTimeMillis(),text(conditions,500).ifBlank{null},aisle.selectedItem as String)) }
                    .onSuccess { dialog.dismiss() }
                    .onFailure { name.error=it.message ?: "Could not save this product." }
            }
        }
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        return dialog
    }
}
