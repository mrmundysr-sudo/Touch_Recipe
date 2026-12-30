// Asked of the page that is open in the app's own browser (Android and iPhone): does it carry a complete recipe as data, the way most recipe
// sites do for search engines? Ingredients and steps both have to be there. Answers "yes" or "". Used by BrowserScreen.kt and tools/patch_ios.py.
(function () {
  try {
    var s = document.querySelectorAll('script[type*="ld+json"]');
    for (var i = 0; i < s.length; i++) {
      var t = s[i].textContent;
      if (/"@type"\s*:\s*(\[[^\]]*)?"(https?:\/\/schema\.org\/)?Recipe"/i.test(t) && /"(recipeIngredient|ingredients)"\s*:\s*(\[\s*[^\]\s]|"\s*[^"\s])/.test(t) &&
        /"recipeInstructions"\s*:\s*(\{|\[\s*[^\]\s]|"\s*[^"\s])/.test(t)) return 'yes';
    }
    var m = document.querySelector('[itemtype*="schema.org/Recipe"]');
    return m && m.querySelector('[itemprop~="recipeIngredient"],[itemprop~="ingredients"]') && m.querySelector('[itemprop~="recipeInstructions"]') ? 'yes' : '';
  } catch (e) { return ''; }
})()
