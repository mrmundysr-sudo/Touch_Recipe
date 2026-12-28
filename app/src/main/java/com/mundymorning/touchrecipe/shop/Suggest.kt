package com.mundymorning.touchrecipe.shop

import java.util.Locale

/** On-device quick-add suggestions: the shopper's own history first, then common groceries. */
internal object Suggest {
    private val common=listOf("Milk","Eggs","Bread","Bananas","Butter","Cheese","Chicken","Apples","Tomatoes","Onions",
        "Lettuce","Potatoes","Coffee","Rice","Pasta","Yogurt","Carrots","Ground beef","Orange juice","Cereal",
        "Sugar","Flour","Olive oil","Salt","Garlic","Lemons","Avocados","Strawberries","Spinach","Bacon",
        "Tortillas","Peanut butter","Jelly","Frozen pizza","Ice cream","Paper towels","Toilet paper","Dish soap",
        "Laundry detergent","Toothpaste")

    private fun onList(state:GroceryState)=state.lines.values.filter{!it.trashed&&!it.checked}.mapTo(hashSetOf()){Names.key(it.label)}

    fun list(state:GroceryState,query:String,limit:Int=8):List<String> {
        val q=query.trim().lowercase(Locale.ROOT)
        val taken=onList(state)
        val history=state.lines.values
            .sortedWith(compareByDescending<Line>{it.staple}.thenByDescending{state.dates[it.key] ?: 0L})
            .map{it.label.replaceFirstChar{c->c.uppercase()}}
        // With nothing typed only the shopper's own items are offered; guesses would be noise.
        val pool=if(q.isEmpty())history else history+common
        val seen=hashSetOf<String>()
        return pool.filter { label ->
            val key=Names.key(label)
            val low=label.lowercase(Locale.ROOT)
            key.isNotBlank() && key !in taken && seen.add(key) &&
                (q.isEmpty() || low.startsWith(q) || low.contains(" $q"))
        }.take(limit)
    }

    /** Staples that are not currently waiting on the list. */
    fun missingStaples(state:GroceryState):List<Line> {
        val taken=onList(state)
        return state.lines.values.filter{it.staple && Names.key(it.label) !in taken}
            .distinctBy{Names.key(it.label)}.sortedBy{it.label.lowercase(Locale.ROOT)}
    }

    /** Plain text for sending the remaining list to another person. */
    fun shareText(lines:List<Line>):String {
        val open=lines.filter{!it.trashed&&!it.checked&&!it.allHave()}
        return "Grocery list\n"+open.groupBy{it.aisle}.entries.joinToString("\n") { (aisle,items) ->
            "\n"+aisle+"\n"+items.joinToString("\n") { r ->
                val q=r.needed().joinToString(" + "){ t ->
                    if(t.unit==UnitSize.EACH) t.amount.pretty() else t.amount.pretty()+" "+t.unit.label
                }
                "• "+r.label.replaceFirstChar{it.uppercase()}+(if(q.isBlank()||q=="1")"" else " ($q)")
            }
        }
    }
}
