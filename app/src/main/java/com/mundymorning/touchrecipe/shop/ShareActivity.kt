package com.mundymorning.touchrecipe.shop

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.Toast

/** "Share → Add to Grocery List" from notes, messages or a recipe app. Nothing is added without review. */
class ShareActivity:Activity() {
    override fun attachBaseContext(base:android.content.Context)=super.attachBaseContext(ShopLook.themed(base))
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val shared=intent.takeIf{it.action==Intent.ACTION_SEND}?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty().take(30000)
        // Recipe and list apps often include headings and links; keep only lines that read as groceries.
        val lines=shared.lineSequence().map(String::trim)
            .filter{it.isNotEmpty() && !it.contains("://") && !it.endsWith(":") && !it.equals("Grocery list",true)}
            .filter{it !in Names.standardAisles}
            .map{it.removePrefix("• ").replace(Regex("""^(.*\S)\s\((\d+(?:\.\d+)?(?: [a-z]+)?)\)$"""),"$2 $1")}
            .take(250).toList()
        if(lines.isEmpty()) { done("There was nothing to add in that text.");return }
        val core=try{GrocerySession.open(this)}catch(e:Exception){done("Couldn’t open your saved list.");return}
        val ui=Ui(this)
        val input=ui.field("One item per line",lines.joinToString("\n"),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply{gravity=Gravity.TOP;minLines=4;maxLines=12}
        ui.form("Add to grocery list",input,"Add","Edit or delete lines before adding.") {
            val parsed=Parse.lines(input.text.toString())
            if(parsed.isEmpty()) { input.error="Enter at least one item.";false }
            else try {
                core.add(parsed,"Shared · "+System.currentTimeMillis())
                Toast.makeText(this,"Added ${parsed.size} to your list",Toast.LENGTH_SHORT).show();true
            } catch(e:Exception) { input.error="Couldn’t save. Please try again.";false }
        }.setOnDismissListener{finish()}
    }
    private fun done(message:String) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show();finish() }
}
