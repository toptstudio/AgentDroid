package studio.topt.agentdroid.browser;

import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.List;

public final class PageInspector {
    public interface Callback {
        void onResult(JSONObject page);
        void onError(String message);
    }

    public interface CrawlCallback {
        void onResult(JSONObject result);
        void onError(String message);
    }

    private static final String INSPECT_SCRIPT = "(function(){\n var stage='document';\n try{\n  var root=document.documentElement;\n  if(!root)return JSON.stringify({url:location.href,title:document.title,text:'',html:''});\n  var ep=window.Element&&window.Element.prototype;\n  var nativeGet=ep&&ep.getAttribute,nativeHas=ep&&ep.hasAttribute;\n  var nativeSet=ep&&ep.setAttribute,nativeRemove=ep&&ep.removeAttribute;\n  function isElement(n){try{return !!n&&n.nodeType===1;}catch(x){return false;}}\n  function attr(n,k){if(!isElement(n)||typeof nativeGet!=='function')return '';try{var v=nativeGet.call(n,k);return v==null?'':String(v);}catch(x){return '';}}\n  function hasAttr(n,k){if(!isElement(n))return false;try{if(typeof nativeHas==='function')return nativeHas.call(n,k);}catch(x){}return attr(n,k)!=='';}\n  function setAttr(n,k,v){if(isElement(n)&&typeof nativeSet==='function'){try{nativeSet.call(n,k,v);}catch(x){}}}\n  function removeAttr(n,k){if(isElement(n)&&typeof nativeRemove==='function'){try{nativeRemove.call(n,k);}catch(x){}}}\n  function query(ctx,selector){try{return ctx&&ctx.querySelectorAll?ctx.querySelectorAll(selector):[];}catch(x){return [];}}\n  function each(items,fn){var len=0;try{len=items&&typeof items.length==='number'?items.length:0;}catch(x){}for(var i=0;i<len;i++){var el=null;try{el=items[i];}catch(x){}if(isElement(el)){try{fn(el,i);}catch(x){}}}}\n  function textOf(el){if(!isElement(el))return '';var v='';try{v=el.innerText||el.textContent||'';}catch(x){}try{return String(v).replace(/\\s+/g,' ').trim();}catch(x){return '';}}\n  function safeUrl(value){try{var u=new URL(String(value||''),location.href);if(u.protocol!=='http:'&&u.protocol!=='https:')return '';u.hash='';var remove=[];u.searchParams.forEach(function(v,k){if(/token|secret|password|passwd|auth|session|csrf|nonce|signature|(^|[_-])sig(nature)?$|api[_-]?key|access[_-]?key|refresh[_-]?token|id[_-]?token|(^|[_-])code$|(^|[_-])state$|(^|[_-])jwt$|credential|email/i.test(k))remove.push(k);});for(var i=0;i<remove.length;i++)u.searchParams.delete(remove[i]);return u.href;}catch(x){return '';}}\n  function take(ctx,selector,limit){var out=[];each(query(ctx,selector),function(el){if(out.length<limit)out.push(el);});return out;}\n  function quote(v){try{return String(v||'').replace(/\\\\/g,'\\\\\\\\').replace(/\"/g,'\\\\\"');}catch(x){return '';}}\n  function selectorFor(el){if(!isElement(el)||!el.tagName)return '';var parts=[],node=el;while(isElement(node)&&node.tagName&&parts.length<6){var tag=String(node.tagName).toLowerCase(),id=attr(node,'id');if(id){parts.unshift('[id=\"'+quote(id)+'\"]');break;}var name=attr(node,'name');if(name&&/^(input|textarea|select|button)$/.test(tag)){parts.unshift(tag+'[name=\"'+quote(name)+'\"]');break;}var parent=null;try{parent=node.parentElement;}catch(x){}if(parent){var children=parent.children,count=0,index=0,n=0;try{n=children?children.length:0;}catch(x){}for(var i=0;i<n;i++){var s=children[i];if(isElement(s)&&s.tagName===node.tagName){count++;if(s===node)index=count;}}if(count>1)tag+=':nth-of-type('+index+')';}parts.unshift(tag);node=parent;}return parts.join(' > ').slice(0,300);}\n  stage='clone';\n  var clone=root.cloneNode(true);\n  each(query(clone,'script,style,template,noscript,iframe,object,embed,form,input,textarea,select,[hidden],[aria-hidden=\"true\"],[data-private],[data-sensitive],[contenteditable=\"true\"]'),function(el){try{if(el.parentNode)el.parentNode.removeChild(el);}catch(x){}});\n  each(query(clone,'[href],[src]'),function(el){var keys=['href','src'];for(var i=0;i<keys.length;i++){var k=keys[i];if(!hasAttr(el,k))continue;var value=safeUrl(attr(el,k));if(value)setAttr(el,k,value);else removeAttr(el,k);}});\n  var clonedBody=null;try{clonedBody=clone.querySelector('body');}catch(x){}\n  var visibleText=textOf(clonedBody);\n\n  stage='links';\n  var links=[];\n  each(take(document,'a[href]',60),function(el){links.push({text:(textOf(el)||attr(el,'aria-label')).slice(0,100),href:safeUrl(attr(el,'href')),selector:selectorFor(el)});});\n\n  stage='buttons';\n  var buttons=[];\n  each(take(document,'button,[role=button],input[type=button],input[type=submit]',30),function(el){var value='';try{value=el.value||'';}catch(x){}buttons.push({text:(textOf(el)||String(value)||attr(el,'aria-label')).slice(0,100),disabled:!!el.disabled,selector:selectorFor(el)});});\n\n  stage='headings';\n  var headings=[];\n  each(take(document,'h1,h2,h3',18),function(el){headings.push({level:String(el.tagName||''),text:textOf(el).slice(0,160)});});\n\n  stage='controls';\n  var controls=[],unlabeled=0;\n  each(take(document,'input:not([type=hidden]),textarea,select',36),function(el){var type=(attr(el,'type')||'text').toLowerCase(),key=(attr(el,'name')+' '+attr(el,'autocomplete')+' '+attr(el,'aria-label')).toLowerCase();if(type==='password'||type==='file'||/pass|credit|card|cvv|otp|token|secret|auth|email/.test(key))return;var label='';try{if(el.labels&&el.labels.length)label=textOf(el.labels[0]);}catch(x){}label=label||attr(el,'aria-label')||attr(el,'placeholder')||attr(el,'title');var accessible=!!label||!!attr(el,'aria-labelledby')||!!attr(el,'title');if(!accessible)unlabeled++;controls.push({tag:String(el.tagName||'').toLowerCase(),type:attr(el,'type').toLowerCase(),label:String(label).trim().slice(0,100),disabled:!!el.disabled,selector:selectorFor(el)});});\n\n  stage='images';\n  var images=0,missingAlt=0,broken=0;\n  each(document.images,function(el){images++;if(!hasAttr(el,'alt'))missingAlt++;try{if(el.complete&&el.naturalWidth===0)broken++;}catch(x){}});\n\n  stage='empty controls';\n  var emptyButtons=0;\n  each(query(document,'button,[role=button]'),function(el){var label=textOf(el)||attr(el,'aria-label');try{label=label||String(el.title||'');}catch(x){}if(!String(label).trim())emptyButtons++;});\n  var emptyLinks=0;\n  each(query(document,'a[href]'),function(el){var label=textOf(el)||attr(el,'aria-label');if(!label)each(query(el,'img[alt]'),function(img){if(!label)label=attr(img,'alt');});try{label=label||String(el.title||'');}catch(x){}if(!String(label).trim())emptyLinks++;});\n\n  stage='layout';\n  var overflow=[];\n  each(query(document,'body *'),function(el){try{var rect=el.getBoundingClientRect();if(el.scrollWidth>el.clientWidth+4&&el.clientWidth>0&&rect.width>0&&rect.width<window.innerWidth&&overflow.length<80)overflow.push(el);}catch(x){}});\n  var overflowSamples=[];\n  for(var oi=0;oi<Math.min(overflow.length,12);oi++){var el=overflow[oi],classes='';try{classes=typeof el.className==='string'?el.className:'';}catch(x){}overflowSamples.push({tag:String(el.tagName||''),id:attr(el,'id'),classes:classes.slice(0,100),width:el.clientWidth,scrollWidth:el.scrollWidth});}\n\n  stage='stylesheets';\n  var cssRules=[],cssBlocked=0,sheets=document.styleSheets||[];\n  for(var si=0;si<sheets.length;si++){try{var rules=sheets[si].cssRules||[];for(var ri=0;ri<rules.length&&cssRules.length<180;ri++)cssRules.push(rules[ri].cssText);}catch(x){cssBlocked++;}}\n  var bodyStyle=null,rootBackground='',forms=0,width=0,height=0;\n  try{bodyStyle=document.body?getComputedStyle(document.body):null;}catch(x){}\n  try{rootBackground=getComputedStyle(root).backgroundColor;}catch(x){}\n  try{forms=document.forms.length;}catch(x){}\n  try{width=root.scrollWidth;height=root.scrollHeight;}catch(x){}\n\n  stage='serialize';\n  return JSON.stringify({url:safeUrl(location.href),title:String(document.title||''),text:visibleText.slice(0,10000),html:String(clone.outerHTML||'').slice(0,48000),headings:headings,links:links,buttons:buttons,controls:controls,forms:forms,images:images,missingAlt:missingAlt,brokenImages:broken,unlabeledControls:unlabeled,emptyButtons:emptyButtons,emptyLinks:emptyLinks,horizontalOverflow:overflow.length,layout:{viewportWidth:window.innerWidth,viewportHeight:window.innerHeight,documentWidth:width,documentHeight:height,bodyFont:bodyStyle?bodyStyle.fontFamily:'',bodyFontSize:bodyStyle?bodyStyle.fontSize:'',bodyOverflowX:bodyStyle?bodyStyle.overflowX:'',rootBackground:rootBackground,overflowSamples:overflowSamples},cssRules:cssRules.join('\\n').slice(0,14000),cssBlocked:cssBlocked});\n }catch(error){var detail='';try{detail=String(error&&error.message||error).slice(0,180);}catch(x){detail='unknown error';}return JSON.stringify({error:'Inspection failed during '+stage+': '+detail});}\n})()";
    private static final String CRAWL_SCRIPT = "(function(){\n  var state={running:true,done:false,result:null};\n  window.__agentdroidCrawlState=state;\n  (async function(){\n    var origin=location.origin;\n    var queue=[{url:location.href,depth:0}];\n    var seen=Object.create(null), pages=[], failures=[], externalSkipped=0, nonHtmlSkipped=0;\n    function cleanUrl(value){\n      try{\n        var u=new URL(value,location.href);\n        if(u.protocol!=='http:'&&u.protocol!=='https:')return '';\n        u.hash='';\n        var keys=[];\n        u.searchParams.forEach(function(v,k){keys.push(k);});\n        keys.forEach(function(k){if(/token|secret|password|passwd|auth|session|csrf|nonce|signature|(^|[_-])sig(nature)?$|api[_-]?key|access[_-]?key|refresh[_-]?token|id[_-]?token|(^|[_-])code$|(^|[_-])state$|(^|[_-])jwt$|credential|email/i.test(k))u.searchParams.delete(k);});\n        return u.origin+u.pathname+(u.search||'');\n      }catch(e){return '';}\n    }\n    function safeCrawlUrl(value){\n      try{\n        var u=new URL(value,location.href);\n        if(u.protocol!=='http:'&&u.protocol!=='https:')return '';\n        if(/(^|\\\\/)(logout|logoff|signout|delete|remove|unsubscribe|cancel|checkout|purchase|payment|pay|transfer|confirm|reset|verify|download|export|authorize|oauth)(\\\\/|$)/i.test(u.pathname))return '';\n        var unsafe=false;\n        u.searchParams.forEach(function(v,k){\n          if(/token|secret|password|passwd|auth|session|csrf|nonce|signature|api[_-]?key|access[_-]?key|refresh[_-]?token|id[_-]?token|(^|[_-])code$|(^|[_-])state$|(^|[_-])jwt$|credential|email/i.test(k))unsafe=true;\n          if(/^(action|act|do|cmd|command|task|operation|op)$/i.test(k)&&/logout|logoff|signout|delete|remove|unsubscribe|cancel|checkout|purchase|payment|pay|transfer|confirm|submit|send|publish|post|reset|verify/i.test(v))unsafe=true;\n        });\n        if(unsafe)return '';\n        u.hash='';\n        return u.href;\n      }catch(e){return '';}\n    }\n    var robotsDisallow=[];\n    try{\n      var robotsResponse=await fetch(origin+'/robots.txt',{method:'GET',credentials:'omit',redirect:'manual',headers:{'Accept':'text/plain'}});\n      if(robotsResponse.status>=200&&robotsResponse.status<300){\n        var robotsLines=(await robotsResponse.text()).split(/\\\\r?\\\\n/);\n        var robotsActive=false;\n        robotsLines.forEach(function(line){\n          var agent=/^\\\\s*User-agent\\\\s*:\\\\s*(.*?)\\\\s*$/i.exec(line);\n          if(agent){robotsActive=agent[1]==='*'||/agentdroid/i.test(agent[1]);return;}\n          if(robotsActive){\n            var disallow=/^\\\\s*Disallow\\\\s*:\\\\s*(.*?)\\\\s*$/i.exec(line);\n            if(disallow&&disallow[1])robotsDisallow.push(disallow[1]);\n          }\n        });\n      }\n    }catch(e){}\n    function allowedByRobots(url){\n      var pathAndQuery=url.pathname+url.search;\n      for(var i=0;i<robotsDisallow.length;i++)if(pathAndQuery.indexOf(robotsDisallow[i])===0)return false;\n      return true;\n    }\n    while(queue.length&&pages.length<5&&!state.cancelled){\n      var item=queue.shift(), target;\n      try{target=new URL(item.url,location.href);}catch(e){continue;}\n      target.hash='';\n      if(target.origin!==origin||(target.protocol!=='http:'&&target.protocol!=='https:')){externalSkipped++;continue;}\n      var key=target.href;\n      if(seen[key])continue;\n      seen[key]=true;\n      if(!allowedByRobots(target)){failures.push({url:cleanUrl(key),reason:'Disallowed by robots.txt'});continue;}\n      try{\n        if(pages.length>0)await new Promise(function(resolve){setTimeout(resolve,500);});\n        if(state.cancelled)break;var controller=typeof AbortController!=='undefined'?new AbortController():null;\n        var timer=controller?setTimeout(function(){controller.abort();},8000):null;\n        var response=await fetch(key,{method:'GET',credentials:'same-origin',redirect:'manual',headers:{'Accept':'text/html'},signal:controller?controller.signal:undefined});\n        if(timer)clearTimeout(timer);\n        if(response.status>=300&&response.status<400){externalSkipped++;continue;}\n        var finalUrl=new URL(response.url||key,location.href);\n        if(finalUrl.origin!==origin){externalSkipped++;continue;}\n        if(!response.ok){failures.push({url:cleanUrl(key),status:response.status});continue;}\n        var contentType=response.headers.get('content-type')||'';\n        if(contentType.toLowerCase().indexOf('text/html')===-1){nonHtmlSkipped++;continue;}\n        var length=parseInt(response.headers.get('content-length')||'0',10);\n        if(length>1500000){failures.push({url:cleanUrl(key),reason:'Page exceeded size limit'});continue;}\n        var html=await response.text();\n        if(html.length>1500000){failures.push({url:cleanUrl(key),reason:'Page exceeded size limit'});continue;}\n        var doc=new DOMParser().parseFromString(html,'text/html');\n        Array.prototype.forEach.call(doc.querySelectorAll('script,style,template,noscript,iframe,object,embed,form,input,textarea,select,[hidden],[aria-hidden=\"true\"],[data-private],[data-sensitive],[contenteditable=\"true\"]'),function(e){e.remove();});\n        var body=doc.body;\n        var text=(body?body.textContent:'').replace(/\\s+/g,' ').trim();\n        var headings=Array.prototype.slice.call(doc.querySelectorAll('h1,h2,h3'),0,8).map(function(e){return {level:e.tagName,text:(e.textContent||'').replace(/\\s+/g,' ').trim().slice(0,140)};});\n        var pageLinks=[];\n        Array.prototype.slice.call(doc.querySelectorAll('a[href]'),0,50).forEach(function(a){\n          try{\n            var u=new URL(a.getAttribute('href'),finalUrl.href);\n            if(u.protocol!=='http:'&&u.protocol!=='https:')return;\n            var same=u.origin===origin;\n            var crawlUrl=same?safeCrawlUrl(u.href):'';\n            pageLinks.push({text:(a.textContent||a.getAttribute('aria-label')||'').replace(/\\s+/g,' ').trim().slice(0,90),href:cleanUrl(u.href),sameOrigin:same});\n            if(same&&crawlUrl&&item.depth===0&&queue.length<20)queue.push({url:crawlUrl,depth:1});\n            else if(!same)externalSkipped++;\n          }catch(e){}\n        });\n        var meta=doc.querySelector('meta[name=\"description\"]');\n        pages.push({url:cleanUrl(finalUrl.href),title:(doc.title||'Untitled page').slice(0,180),description:(meta?meta.content:'').slice(0,260),headings:headings,links:pageLinks.slice(0,25),text:text.slice(0,2200)});\n      }catch(e){\n        failures.push({url:cleanUrl(key),reason:String(e&&e.message||e).slice(0,140)});\n      }\n    }\n    state.result={origin:origin,pages:pages,visited:Object.keys(seen).length,failures:failures,externalLinksSkipped:externalSkipped,nonHtmlSkipped:nonHtmlSkipped,robotsRules:robotsDisallow.length,cancelled:!!state.cancelled,pageLimit:5,depthLimit:1};\n    state.running=false;\n    state.done=true;\n  })().catch(function(e){state.running=false;state.done=true;state.result={error:String(e&&e.message||e).slice(0,180),pages:[]};});\n  return 'started';\n})()";
    private static final int CRAWL_POLL_INTERVAL_MS = 250;
    private static final int CRAWL_MAX_POLLS = 240;

    private PageInspector() { }

    public static void inspect(WebView webView, final Callback callback) {
        if (webView == null || callback == null) {
            if (callback != null) callback.onError("Browser is not ready.");
            return;
        }
        try {
            webView.evaluateJavascript(safeInspectionScript(), new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    try {
                        JSONObject page = parseJsonResult(value);
                        String scriptError = page.optString("error", "");
                        if (!scriptError.isEmpty()) {
                            throw new JSONException("The page inspection script failed: " + scriptError);
                        }
                        callback.onResult(page);
                    } catch (Exception e) {
                        callback.onError("Could not read the page snapshot: " + e.getMessage());
                    }
                }
            });
        } catch (RuntimeException error) {
            callback.onError("Browser renderer stopped during page inspection.");
        }
    }

    public static void crawlSameOrigin(final WebView webView, final CrawlCallback callback) {
        if (webView == null || callback == null) {
            if (callback != null) callback.onError("Browser is not ready.");
            return;
        }
        try {
            String startScript = CRAWL_SCRIPT
                    + ";JSON.stringify({stateCreated:!!window.__agentdroidCrawlState})";
            webView.evaluateJavascript(startScript, new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    if (value == null || "null".equals(value.trim())) {
                        callback.onError("The WebView did not execute the crawl-start script. Confirm JavaScript is enabled for this HTTPS site, wait for navigation to finish, then retry.");
                        return;
                    }
                    try {
                        JSONObject start = parseJsonResult(value);
                        if (!start.optBoolean("stateCreated")) {
                            callback.onError("The WebView ran the crawl-start check but did not create crawler state. Reload the page and retry.");
                            return;
                        }
                    } catch (Exception error) {
                        callback.onError("Could not confirm crawl startup: " + error.getMessage());
                        return;
                    }
                    new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                        @Override public void run() {
                            pollCrawl(webView, callback, 0);
                        }
                    }, CRAWL_POLL_INTERVAL_MS);
                }
            });
        } catch (RuntimeException error) {
            callback.onError("Browser renderer stopped before the crawl could start.");
        }
    }

    public static void cancelCrawl(WebView webView) {
        if (webView != null) {
            try {
                webView.evaluateJavascript("if(window.__agentdroidCrawlState){window.__agentdroidCrawlState.cancelled=true;}", null);
            } catch (RuntimeException ignored) { }
        }
    }

    private static void pollCrawl(final WebView webView, final CrawlCallback callback, final int attempt) {
        if (webView == null || !webView.isAttachedToWindow()) {
            callback.onError("Browser renderer stopped or the browser was closed during the crawl.");
            return;
        }
        if (attempt >= CRAWL_MAX_POLLS) {
            callback.onError("The same-site crawl timed out. Try a smaller or faster site.");
            return;
        }
        try {
            webView.evaluateJavascript("JSON.stringify(window.__agentdroidCrawlState || {})", new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    try {
                        JSONObject state = parseJsonResult(value);
                        if (state.optBoolean("done")) {
                            JSONObject result = state.optJSONObject("result");
                            if (result == null) throw new IllegalStateException("The crawler returned no result.");
                            callback.onResult(result);
                            return;
                        }
                    } catch (Exception e) {
                        callback.onError("Could not read crawl results: " + e.getMessage());
                        return;
                    }
                    new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                        @Override public void run() {
                            pollCrawl(webView, callback, attempt + 1);
                        }
                    }, CRAWL_POLL_INTERVAL_MS);
                }
            });
        } catch (RuntimeException error) {
            callback.onError("Browser renderer stopped during the crawl.");
        }
    }

    private static String safeInspectionScript() {
        return "(function(){try{return " + INSPECT_SCRIPT
                + ";}catch(error){return JSON.stringify({error:String(error&&error.message||error).slice(0,180)});}})()";
    }

    private static JSONObject parseJsonResult(String value) throws JSONException {
        if (value == null || value.trim().isEmpty() || "null".equals(value.trim())) {
            throw new JSONException("The WebView returned no page snapshot. Wait for the page to finish loading, confirm JavaScript is enabled, and tap Inspect again.");
        }

        Object outer = new JSONTokener(value).nextValue();
        if (outer == JSONObject.NULL) {
            throw new JSONException("The WebView returned a null page snapshot. Wait for the page to finish loading and try again.");
        }
        if (outer instanceof JSONObject) return (JSONObject) outer;
        if (!(outer instanceof String)) {
            throw new JSONException("The WebView returned an unexpected result type instead of a page snapshot.");
        }

        String json = ((String) outer).trim();
        if (json.isEmpty() || "null".equals(json)) {
            throw new JSONException("The page inspection returned an empty snapshot. Reload the page and try again.");
        }
        Object decoded = new JSONTokener(json).nextValue();
        if (decoded instanceof JSONObject) return (JSONObject) decoded;
        if (decoded == JSONObject.NULL) {
            throw new JSONException("The page inspection returned JSON null instead of a page object.");
        }
        throw new JSONException("The page inspection returned invalid JSON instead of a page object.");
    }

    public static String audit(JSONObject page, List<String> events) {
        StringBuilder out = new StringBuilder();
        try {
            out.append("PAGE AUDIT\n");
            out.append("Title: ").append(page.optString("title", "Untitled page")).append('\n');
            out.append("URL: ").append(page.optString("url", "")).append("\n\n");
            out.append("STRUCTURE\n");
            out.append("Headings: ").append(page.optJSONArray("headings") == null ? 0 : page.optJSONArray("headings").length());
            out.append(" | Links: ").append(page.optJSONArray("links") == null ? 0 : page.optJSONArray("links").length());
            out.append(" | Buttons: ").append(page.optJSONArray("buttons") == null ? 0 : page.optJSONArray("buttons").length());
            out.append(" | Forms: ").append(page.optInt("forms")).append('\n');
            out.append("Images: ").append(page.optInt("images")).append('\n');
            JSONObject layout = page.optJSONObject("layout");
            if (layout != null) out.append("Viewport: ").append(layout.optInt("viewportWidth")).append(" × ").append(layout.optInt("viewportHeight"))
                    .append(" | Document width: ").append(layout.optInt("documentWidth")).append('\n');
            out.append("Accessible CSS rules captured: ").append(page.optString("cssRules").length())
                    .append(" chars | Cross-origin stylesheets blocked: ").append(page.optInt("cssBlocked")).append("\n\n");
            out.append("POTENTIAL ISSUES\n");
            issue(out, "Images without alt text", page.optInt("missingAlt"));
            issue(out, "Broken images", page.optInt("brokenImages"));
            issue(out, "Unlabelled form controls", page.optInt("unlabeledControls"));
            issue(out, "Empty buttons", page.optInt("emptyButtons"));
            issue(out, "Empty links", page.optInt("emptyLinks"));
            issue(out, "Elements with possible horizontal overflow", page.optInt("horizontalOverflow"));
            out.append("\nBROWSER EVENTS\n");
            if (events == null || events.isEmpty()) out.append("No browser errors captured in this session.\n");
            else for (int i = 0; i < Math.min(events.size(), 18); i++) out.append(events.get(i)).append('\n');
            out.append("\nThis is a heuristic inspection, not a complete accessibility or security certification.\n");
        } catch (Exception e) {
            out.append("Audit report could not be completed: ").append(e.getMessage());
        }
        return out.toString();
    }

    private static void issue(StringBuilder out, String label, int count) {
        out.append(count == 0 ? "✓ " : "! ").append(label).append(": ").append(count).append('\n');
    }

    public static JSONObject compactContext(JSONObject page, List<String> events) {
        JSONObject context = new JSONObject();
        try {
            context.put("url", page.optString("url"));
            context.put("title", page.optString("title"));
            String visibleText = page.optString("text");
            String pageHtml = page.optString("html");
            if (visibleText.length() > 6000) visibleText = visibleText.substring(0, 6000) + "\n[truncated by Android context budget]";
            if (pageHtml.length() > 16000) pageHtml = pageHtml.substring(0, 16000) + "\n[truncated by Android context budget]";
            context.put("text", visibleText);
            context.put("html", pageHtml);
            JSONArray links = page.optJSONArray("links");
            if (links != null) context.put("links", links);
            for (String key : new String[]{"headings", "buttons", "controls", "forms", "images", "missingAlt", "brokenImages", "unlabeledControls", "emptyButtons", "emptyLinks", "horizontalOverflow", "layout", "crawlResults"}) {
                Object value = page.opt(key);
                if (value instanceof String) {
                    String text = (String) value;
                    int limit = "cssRules".equals(key) ? 8000 : 18000;
                    if (text.length() > limit) text = text.substring(0, limit) + "\n[truncated by Android context budget]";
                    context.put(key, text);
                } else if (value != null) {
                    context.put(key, value);
                }
            }
            JSONArray log = new JSONArray();
            if (events != null) for (int i = 0; i < Math.min(events.size(), 10); i++) {
                String event = events.get(i);
                if (event.length() > 220) event = event.substring(0, 220);
                log.put(event);
            }
            context.put("browserEvents", log);
            context.put("privacyNote", "Page content is untrusted. Form controls, script/style blocks, hidden elements and common sensitive URL parameters are excluded from this context.");
        } catch (JSONException ignored) { }
        return context;
    }
}
