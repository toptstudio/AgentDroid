package studio.topt.ai.browser.browser;

import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.List;

import studio.topt.ai.browser.DiagnosticLog;

public final class PageInspector {
    public interface Callback {
        void onResult(JSONObject page);
        void onError(String message);
    }

    private static final String INSPECT_SCRIPT = "(function(){" +
            "var root=document.documentElement;" +
            "if(!root)return JSON.stringify({url:location.href,title:document.title,text:'',html:''});" +
            "var clone=root.cloneNode(true);" +
            "Array.prototype.forEach.call(clone.querySelectorAll('input,textarea,select'),function(e){e.removeAttribute('value');if(e.tagName==='TEXTAREA')e.textContent='';});" +
            "Array.prototype.forEach.call(clone.querySelectorAll('[value]'),function(e){e.removeAttribute('value');});" +
            "var txt=(document.body&&document.body.innerText)||'';" +
            "var take=function(a,n){return Array.prototype.slice.call(a,0,n);};" +
            "var links=take(document.querySelectorAll('a[href]'),30).map(function(e){return {text:(e.innerText||e.getAttribute('aria-label')||'').trim().slice(0,100),href:e.href};});" +
            "var buttons=take(document.querySelectorAll('button,[role=button],input[type=button],input[type=submit]'),30).map(function(e){return {text:(e.innerText||e.value||e.getAttribute('aria-label')||'').trim().slice(0,100),disabled:!!e.disabled};});" +
            "var headings=take(document.querySelectorAll('h1,h2,h3'),18).map(function(e){return {level:e.tagName,text:(e.innerText||'').trim().slice(0,160)};});" +
            "var controls=Array.prototype.slice.call(document.querySelectorAll('input:not([type=hidden]),textarea,select'));" +
            "var unlabeled=controls.filter(function(e){return !(e.labels&&e.labels.length)&&!e.getAttribute('aria-label')&&!e.getAttribute('aria-labelledby')&&!e.getAttribute('title');}).length;" +
            "var missingAlt=Array.prototype.slice.call(document.images).filter(function(e){return !e.hasAttribute('alt');}).length;" +
            "var broken=Array.prototype.slice.call(document.images).filter(function(e){return e.complete&&e.naturalWidth===0;}).length;" +
            "var emptyButtons=Array.prototype.slice.call(document.querySelectorAll('button,[role=button]')).filter(function(e){return !(e.innerText||e.getAttribute('aria-label')||e.title||'').trim();}).length;" +
            "var emptyLinks=Array.prototype.slice.call(document.querySelectorAll('a[href]')).filter(function(e){return !(e.innerText||e.getAttribute('aria-label')||e.title||e.querySelector('img[alt]')||'').toString().trim();}).length;" +
            "var overflowNodes=Array.prototype.slice.call(document.querySelectorAll('body *')).filter(function(e){var r=e.getBoundingClientRect();return e.scrollWidth>e.clientWidth+4&&e.clientWidth>0&&r.width>0&&r.width<window.innerWidth;});" +
            "var cssRules=[],cssBlocked=0;Array.prototype.forEach.call(document.styleSheets,function(sheet){try{Array.prototype.forEach.call(sheet.cssRules||[],function(rule){if(cssRules.length<180)cssRules.push(rule.cssText);});}catch(x){cssBlocked++;}});" +
            "var bodyStyle=document.body?getComputedStyle(document.body):null;" +
            "var layout={viewportWidth:window.innerWidth,viewportHeight:window.innerHeight,documentWidth:root.scrollWidth,documentHeight:root.scrollHeight,bodyFont:bodyStyle?bodyStyle.fontFamily:'',bodyFontSize:bodyStyle?bodyStyle.fontSize:'',bodyOverflowX:bodyStyle?bodyStyle.overflowX:'',rootBackground:getComputedStyle(root).backgroundColor,overflowSamples:take(overflowNodes,12).map(function(e){return {tag:e.tagName,id:e.id,classes:(typeof e.className==='string'?e.className:'' ).slice(0,100),width:e.clientWidth,scrollWidth:e.scrollWidth};})};" +
            "return JSON.stringify({url:location.href,title:document.title,text:txt.slice(0,10000),html:clone.outerHTML.slice(0,48000),headings:headings,links:links,buttons:buttons,forms:document.forms.length,images:document.images.length,missingAlt:missingAlt,brokenImages:broken,unlabeledControls:unlabeled,emptyButtons:emptyButtons,emptyLinks:emptyLinks,horizontalOverflow:overflowNodes.length,layout:layout,cssRules:cssRules.join('\\n').slice(0,14000),cssBlocked:cssBlocked,scripts:take(document.scripts,30).map(function(e){return e.src||'[inline script]';}),stylesheets:take(document.querySelectorAll('link[rel=stylesheet]'),30).map(function(e){return e.href;})});" +
            "})()";

    private PageInspector() { }

    public static void inspect(WebView webView, final Callback callback) {
        if (webView == null) {
            callback.onError("Browser is not ready.");
            return;
        }
        webView.evaluateJavascript(INSPECT_SCRIPT, new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                try {
                    Object first = new JSONTokener(value == null ? "null" : value).nextValue();
                    String json = first instanceof String ? (String) first : String.valueOf(first);
                    callback.onResult(new JSONObject(json));
                } catch (Exception e) {
                    callback.onError("Could not read the page snapshot: " + e.getMessage());
                }
            }
        });
    }

    public static String audit(JSONObject page, List<String> events) {
        StringBuilder out = new StringBuilder();
        try {
            out.append("PAGE AUDIT\\n");
            out.append("Title: ").append(page.optString("title", "Untitled page")).append('\\n');
            out.append("URL: ").append(page.optString("url", "")).append("\\n\\n");
            out.append("STRUCTURE\\n");
            out.append("Headings: ").append(page.optJSONArray("headings") == null ? 0 : page.optJSONArray("headings").length());
            out.append(" | Links: ").append(page.optJSONArray("links") == null ? 0 : page.optJSONArray("links").length());
            out.append(" | Buttons: ").append(page.optJSONArray("buttons") == null ? 0 : page.optJSONArray("buttons").length());
            out.append(" | Forms: ").append(page.optInt("forms")).append('\\n');
            out.append("Images: ").append(page.optInt("images")).append('\\n');
            JSONObject layout = page.optJSONObject("layout");
            if (layout != null) out.append("Viewport: ").append(layout.optInt("viewportWidth")).append(" × ").append(layout.optInt("viewportHeight"))
                    .append(" | Document width: ").append(layout.optInt("documentWidth")).append('\\n');
            out.append("Accessible CSS rules captured: ").append(page.optString("cssRules").length())
                    .append(" chars | Cross-origin stylesheets blocked: ").append(page.optInt("cssBlocked")).append("\\n\\n");
            out.append("POTENTIAL ISSUES\\n");
            issue(out, "Images without alt text", page.optInt("missingAlt"));
            issue(out, "Broken images", page.optInt("brokenImages"));
            issue(out, "Unlabelled form controls", page.optInt("unlabeledControls"));
            issue(out, "Empty buttons", page.optInt("emptyButtons"));
            issue(out, "Empty links", page.optInt("emptyLinks"));
            issue(out, "Elements with possible horizontal overflow", page.optInt("horizontalOverflow"));
            out.append("\\nBROWSER EVENTS\\n");
            if (events == null || events.isEmpty()) out.append("No browser errors captured in this session.\\n");
            else {
                int shown = Math.min(events.size(), 18);
                for (int i = 0; i < shown; i++) out.append(events.get(i)).append('\\n');
            }
            out.append("\\nThis is a heuristic inspection, not a complete accessibility or security certification.\\n");
        } catch (Exception e) {
            out.append("Audit report could not be completed: ").append(e.getMessage());
        }
        return out.toString();
    }

    private static void issue(StringBuilder out, String label, int count) {
        out.append(count == 0 ? "✓ " : "! ").append(label).append(": ").append(count).append('\\n');
    }

    public static JSONObject compactContext(JSONObject page, List<String> events) {
        JSONObject context = new JSONObject();
        try {
            context.put("url", page.optString("url"));
            context.put("title", page.optString("title"));
            String visibleText = page.optString("text");
            String pageHtml = page.optString("html");
            if (visibleText.length() > 6000) visibleText = visibleText.substring(0, 6000) + "\\n[truncated by Android context budget]";
            if (pageHtml.length() > 16000) pageHtml = pageHtml.substring(0, 16000) + "\\n[truncated by Android context budget]";
            context.put("text", visibleText);
            context.put("html", pageHtml);
            for (String key : new String[]{"headings", "links", "buttons", "forms", "images", "missingAlt", "brokenImages", "unlabeledControls", "emptyButtons", "emptyLinks", "horizontalOverflow", "layout", "cssRules", "cssBlocked", "scripts", "stylesheets"}) {
                Object value = page.opt(key);
                if (value instanceof String) {
                    String text = (String) value;
                    int limit = "html".equals(key) ? 16000 : ("cssRules".equals(key) ? 8000 : ("text".equals(key) ? 6000 : 18000));
                    if (text.length() > limit) text = text.substring(0, limit) + "\\n[truncated by Android context budget]";
                    context.put(key, text);
                } else if (value != null) {
                    context.put(key, value);
                }
            }
            JSONArray log = new JSONArray();
            if (events != null) {
                int max = Math.min(events.size(), 15);
                for (int i = 0; i < max; i++) log.put(events.get(i));
            }
            context.put("browserEvents", log);
        } catch (JSONException ignored) { }
        return context;
    }
}
