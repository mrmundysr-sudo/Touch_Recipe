package com.mundymorning.touchrecipe.shop

/** A displayed label can only be confirmed against the explicit current product. */
internal class ProductCapture {
    var pending: String? = null
        private set
    var blocked = false
        private set
    private var ignored: String? = null
    var generation: Int = 0
        private set
    fun restore(code:String?,paused:Boolean) {
        pending=Smart.productCode(code);blocked=paused;ignored=null;generation++
    }
    fun observe(raw: String?) {
        if(raw == null) return
        if (pending == null && raw != ignored) {
            pending = raw
            ignored = null
        }
        if (pending != null && pending != raw) blocked = true
    }
    fun skip() { ignored = pending; pending = null; blocked = true; generation++ }
    fun next() { pending = null; blocked = false; ignored = null; generation++ }
}

/** No raw receipt text; only the already-filtered item records participate. */
internal fun receiptCaptureFingerprint(parsed:List<ReceiptLine>,store:String?,date:Long?,manual:List<Pair<String,Long>>):String {
    fun normalized(value:String)=value.trim().lowercase(java.util.Locale.ROOT).replace(Regex("\\s+")," ")
    val source=if(parsed.any{it.name.isNotBlank()})
        parsed.map{"${normalized(it.name)}:${it.cents}:${it.code.orEmpty()}"}
    else manual.map{"${normalized(it.first)}:${it.second}:"}
    val dateKey=date?.let{java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()}.orEmpty()
    val stable=source.sorted().joinToString("\n",prefix=normalized(store.orEmpty())+"\n"+dateKey+"\n")
    return java.security.MessageDigest.getInstance("SHA-256").digest(stable.toByteArray()).joinToString(""){"%02x".format(it)}
}

/** A package-size hint is only a suggestion, never a confirmed quantity. */
internal fun readPackageSize(label:String):String? {
    val pattern=Regex("""\b\d{1,4}(?:[.,]\d{1,2})?\s*(?:fl\.?\s?oz|oz|lbs?|ml|kg|g|liters?|l|ct|count)\b""",RegexOption.IGNORE_CASE)
    return pattern.findAll(label).map{it.value.trim()}.distinct().toList().singleOrNull()
}
