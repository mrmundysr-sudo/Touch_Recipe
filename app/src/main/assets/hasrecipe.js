// Asked of the page that is open in the app's own browser (Android and iPhone): does it carry a complete recipe as data, the way most recipe
// sites do for search engines? Ingredients and steps both have to be there. Answers "yes", "" or, while a website is still making sure that a person
// is reading and shows next to nothing else, "wait". Used by BrowserScreen.kt and tools/patch_ios.py.
(function () {
  try {
    var s = document.querySelectorAll('script[type*="ld+json"]');
    for (var i = 0; i < s.length; i++) {
      var t = s[i].textContent;
      if (/"@type"\s*:\s*(\[[^\]]*)?"(https?:\/\/schema\.org\/)?Recipe"/i.test(t) && /"(recipeIngredient|ingredients)"\s*:\s*(\[\s*[^\]\s]|"\s*[^"\s])/.test(t) &&
        /"recipeInstructions"\s*:\s*(\{|\[\s*[^\]\s]|"\s*[^"\s])/.test(t)) return 'yes';
    }
    var m = document.querySelector('[itemtype*="schema.org/Recipe"]');
    if (m && m.querySelector('[itemprop~="recipeIngredient"],[itemprop~="ingredients"]') && m.querySelector('[itemprop~="recipeInstructions"]')) return 'yes';
    var b = document.body, few = !b || (b.innerText || '').trim().length < 1500, asks = !!document.querySelector('#px-captcha,iframe[src*="captcha-delivery.com"]');
    for (var j = 0; few && !asks && j < document.scripts.length; j++) asks = document.scripts[j].textContent.indexOf('_cf_chl_opt') >= 0;
    return few && asks ? 'wait' : '';
  } catch (e) { return ''; }
})()
