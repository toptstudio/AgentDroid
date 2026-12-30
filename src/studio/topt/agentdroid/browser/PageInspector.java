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

    private static final String INSPECT_SCRIPT = "(function(){\n  var root=document.documentElement;\n  if(!root)return JSON.stringify({url:location.href,title:document.title,text:'',html:''});\n  var clone=root.cloneNode(true);\n  Array.prototype.forEach.call(clone.querySelectorAll('script,style,template,noscript,iframe,object,embed,form,input,textarea,select,[hidden],[aria-hidden=\"true\"],[data-private],[data-sensitive],[contenteditable=\"true\"]'),function(e){e.remove();});\n  var cleanUrl=function(value){\n    try{\n      var u=new URL(value,location.href);\n      if(u.protocol!=='http:'&&u.protocol!=='https:')return '';\n      u.hash='';\n      var keys=[];u.searchParams.forEach(function(v,k){keys.push(k);});\n      keys.forEach(function(k){if(/token|secret|password|passwd|auth|session|csrf|nonce|signature|(^|[_-])sig(nature)?$|api[_-]?key|access[_-]?key|refresh[_-]?token|id[_-]?token|(^|[_-])code$|(^|[_-])state$|(^|[_-])jwt$|credential|email/i.test(k))u.searchParams.delete(k);});\n      return u.href;\n    }catch(e){return '';}\n  };\n  Array.prototype.forEach.call(clone.querySelectorAll('[href],[src]'),function(e){\n    ['href','src'].forEach(function(a){if(e.hasAttribute(a)){var value=cleanUrl(e.getAttribute(a));if(value)e.setAttribute(a,value);else e.removeAttribute(a);}});\n  });\n  var body=clone.querySelector('body');\n  var txt=(body?body.textContent:'').replace(/\\s+/g,' ').trim();\n  var take=function(a,n){return Array.prototype.slice.call(a,0,n);};\n  var quoteAttr=function(s){return String(s||'').replace(/\\\\/g,'\\\\\\\\').replace(/\"/g,'\\\\\"');};\n  var selectorFor=function(e){\n    if(!e||!e.tagName)return '';\n    var parts=[],node=e;\n    while(node&&node.nodeType===1&&parts.length<6){\n      var tag=node.tagName.toLowerCase();\n      var id=node.getAttribute('id');\n      if(id){parts.unshift('[id=\"'+quoteAttr(id)+'\"]');break;}\n      var name=node.getAttribute('name');\n      if(name&&/^(input|textarea|select|button)$/.test(tag)){parts.unshift(tag+'[name=\"'+quoteAttr(name)+'\"]');break;}\n      var parent=node.parentElement;\n      if(parent){\n        var siblings=Array.prototype.filter.call(parent.children,function(s){return s.tagName===node.tagName;});\n        if(siblings.length>1)tag+=':nth-of-type('+(siblings.indexOf(node)+1)+')';\n      }\n      parts.unshift(tag);\n      node=parent;\n    }\n    return parts.join(' > ').slice(0,300);\n  };\n  var links=take(document.querySelectorAll('a[href]'),60).map(function(e){return {text:(e.innerText||e.getAttribute('aria-label')||'').trim().slice(0,100),href:cleanUrl(e.href),selector:selectorFor(e)};});\n  var buttons=take(document.querySelectorAll('button,[role=button],input[type=button],input[type=submit]'),30).map(function(e){return {text:(e.innerText||e.value||e.getAttribute('aria-label')||'').trim().slice(0,100),disabled:!!e.disabled,selector:selectorFor(e)};});\n  var headings=take(document.querySelectorAll('h1,h2,h3'),18).map(function(e){return {level:e.tagName,text:(e.innerText||'').trim().slice(0,160)};});\n  var controls=take(document.querySelectorAll('input:not([type=hidden]),textarea,select'),36).filter(function(e){\n    var type=(e.getAttribute('type')||'text').toLowerCase();\n    var key=((e.getAttribute('name')||'')+' '+(e.getAttribute('autocomplete')||'')+' '+(e.getAttribute('aria-label')||'')).toLowerCase();\n    return type!=='password'&&type!=='file'&&!/pass|credit|card|cvv|otp|token|secret|auth|email/.test(key);\n  }).map(function(e){\n    var label=(e.labels&&e.labels.length?e.labels[0].innerText:'')||e.getAttribute('aria-label')||e.getAttribute('placeholder')||e.getAttribute('title')||'';\n    return {tag:e.tagName.toLowerCase(),type:(e.getAttribute('type')||'').toLowerCase(),label:String(label).trim().slice(0,100),disabled:!!e.disabled,selector:selectorFor(e)};\n  });\n  var unlabeled=controls.filter(function(e){return !(e.labels&&e.labels.length)&&!e.getAttribute('aria-label')&&!e.getAttribute('aria-labelledby')&&!e.getAttribute('title');}).length;\n  var missingAlt=Array.prototype.slice.call(document.images).filter(function(e){return !e.hasAttribute('alt');}).length;\n  var broken=Array.prototype.slice.call(document.images).filter(function(e){return e.complete&&e.naturalWidth===0;}).length;\n  var emptyButtons=Array.prototype.slice.call(document.querySelectorAll('button,[role=button]')).filter(function(e){return !(e.innerText||e.getAttribute('aria-label')||e.title||'').trim();}).length;\n  var emptyLinks=Array.prototype.slice.call(document.querySelectorAll('a[href]')).filter(function(e){return !(e.innerText||e.getAttribute('aria-label')||e.title||(e.querySelector('img[alt]')&&e.querySelector('img[alt]').alt)||'').toString().trim();}).length;\n  var overflowNodes=Array.prototype.slice.call(document.querySelectorAll('body *')).filter(function(e){return e.scrollWidth>e.clientWidth+4&&e.clientWidth>0&&e.getBoundingClientRect().width>0&&e.getBoundingClientRect().width<window.innerWidth;});\n  var cssRules=[],cssBlocked=0;\n  Array.prototype.forEach.call(document.styleSheets,function(sheet){try{Array.prototype.forEach.call(sheet.cssRules||[],function(rule){if(cssRules.length<180)cssRules.push(rule.cssText);});}catch(x){cssBlocked++;}});\n  var bodyStyle=document.body?getComputedStyle(document.body):null;\n  var layout={viewportWidth:window.innerWidth,viewportHeight:window.innerHeight,documentWidth:root.scrollWidth,documentHeight:root.scrollHeight,bodyFont:bodyStyle?bodyStyle.fontFamily:'',bodyFontSize:bodyStyle?bodyStyle.fontSize:'',bodyOverflowX:bodyStyle?bodyStyle.overflowX:'',rootBackground:getComputedStyle(root).backgroundColor,overflowSamples:take(overflowNodes,12).map(function(e){return {tag:e.tagName,id:e.id,classes:(typeof e.className==='string'?e.className:'').slice(0,100),width:e.clientWidth,scrollWidth:e.scrollWidth};})};\n  return JSON.stringify({url:cleanUrl(location.href),title:document.title,text:txt.slice(0,10000),html:clone.outerHTML.slice(0,48000),headings:headings,links:links,buttons:buttons,controls:controls,forms:document.forms.length,images:document.images.length,missingAlt:missingAlt,brokenImages:broken,unlabeledControls:unlabeled,emptyButtons:emptyButtons,emptyLinks:emptyLinks,horizontalOverflow:overflowNodes.length,layout:layout,cssRules:cssRules.join('\\n').slice(0,14000),cssBlocked:cssBlocked});\n})()";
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
            webView.evaluateJavascript(CRAWL_SCRIPT, new ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    if (value == null || "null".equals(value.trim())) {
                        callback.onError("The WebView did not start the site crawl. Wait for the page to finish loading, confirm JavaScript is enabled, and retry.");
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
