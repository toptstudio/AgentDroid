package studio.topt.agentdroid.agent;

import android.net.Uri;
import android.util.Base64;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class AgentActionExecutor {
    public interface Callback {
        void onComplete(String result);
    }

    private AgentActionExecutor() { }

    public static void execute(final WebView browser, JSONObject action, final Callback callback) {
        if (browser == null || action == null || callback == null) {
            if (callback != null) callback.onComplete("Browser action could not be started.");
            return;
        }
        String type = action.optString("action", "").trim().toLowerCase(Locale.ROOT);
        try {
            if ("navigate".equals(type)) {
                String target = safeWebUrl(action.optString("url", ""));
                if (target == null) {
                    callback.onComplete("Blocked navigation: only valid HTTP or HTTPS web addresses are allowed.");
                    return;
                }
                browser.loadUrl(target);
                callback.onComplete("Navigating to " + target);
                return;
            }
            if ("back".equals(type)) {
                if (browser.canGoBack()) browser.goBack();
                callback.onComplete("Went back one page.");
                return;
            }
            if ("forward".equals(type)) {
                if (browser.canGoForward()) browser.goForward();
                callback.onComplete("Moved forward one page.");
                return;
            }
            if ("reload".equals(type)) {
                browser.reload();
                callback.onComplete("Reloaded the current page.");
                return;
            }
            if ("scroll_down".equals(type) || "scroll_up".equals(type)) {
                int amount = Math.max(240, Math.min(1100, action.optInt("amount", 650)));
                int delta = "scroll_down".equals(type) ? amount : -amount;
                browser.evaluateJavascript("window.scrollBy(0," + delta + "); 'scrolled';", new ValueCallback<String>() {
                    @Override public void onReceiveValue(String value) { callback.onComplete("Scrolled the page."); }
                });
                return;
            }
            if ("click".equals(type)) {
                String selector = action.optString("selector", "").trim();
                if (selector.isEmpty() || selector.length() > 360) {
                    callback.onComplete("A valid CSS selector is required for a click action.");
                    return;
                }
                String script = "(function(){var e;try{e=document.querySelector(" + JSONObject.quote(selector) + ");}catch(x){return JSON.stringify({ok:false,reason:'Invalid CSS selector'});}if(!e)return JSON.stringify({ok:false,reason:'Element not found'});var t=((e.innerText||e.value||e.getAttribute('aria-label')||e.title||'')+'').trim();var tag=(e.tagName||'').toLowerCase();var typ=(e.getAttribute('type')||'').toLowerCase();var d=((e.getAttribute('name')||'')+' '+(e.getAttribute('href')||'')+' '+t).toLowerCase();if(tag==='input'&&(typ==='submit'||typ==='image'||typ==='reset'))return JSON.stringify({ok:false,blocked:true,reason:'Form submission controls must be used manually.'});if(tag==='button'&&(typ==='submit'||(!typ&&e.closest('form'))))return JSON.stringify({ok:false,blocked:true,reason:'Form submission controls must be used manually.'});if(/\\b(pay|purchase|buy|place order|delete|remove|send|submit|transfer|checkout|publish|post|confirm payment)\\b/.test(d))return JSON.stringify({ok:false,blocked:true,reason:'This looks like a consequential action. Complete it manually after reviewing the page.'});if(e.disabled||e.getAttribute('aria-disabled')==='true')return JSON.stringify({ok:false,reason:'Element is disabled'});var r=e.getBoundingClientRect();if(!r.width||!r.height||getComputedStyle(e).visibility==='hidden'||getComputedStyle(e).display==='none')return JSON.stringify({ok:false,reason:'Element is not visible'});e.click();return JSON.stringify({ok:true,reason:'Clicked '+(t||e.tagName)});})()";
                evaluateResult(browser, script, callback);
                return;
            }
            if ("type".equals(type)) {
                String selector = action.optString("selector", "").trim();
                String text = action.optString("text", "");
                if (selector.isEmpty() || selector.length() > 360 || text.length() > 4000) {
                    callback.onComplete("A valid selector and shorter text are required.");
                    return;
                }
                String selectorB64 = Base64.encodeToString(selector.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                String textB64 = Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                String script = "(function(){function d(b){var s=atob(b),p='';for(var i=0;i<s.length;i++){var h=s.charCodeAt(i).toString(16);p+='%'+('0'+h).slice(-2);}return decodeURIComponent(p);}var sel,v;try{sel=d(" + JSONObject.quote(selectorB64) + ");v=d(" + JSONObject.quote(textB64) + ");}catch(x){return JSON.stringify({ok:false,reason:'Invalid encoded input'});}var e;try{e=document.querySelector(sel);}catch(x){return JSON.stringify({ok:false,reason:'Invalid CSS selector'});}if(!e)return JSON.stringify({ok:false,reason:'Element not found'});var tag=e.tagName.toLowerCase(),typ=(e.getAttribute('type')||'').toLowerCase(),name=(e.getAttribute('name')||'').toLowerCase(),auto=(e.getAttribute('autocomplete')||'').toLowerCase();if(typ==='password'||typ==='file'||/pass|credit|card|cvv|otp|token/.test(name+' '+auto))return JSON.stringify({ok:false,blocked:true,reason:'Sensitive or file inputs must be handled manually.'});if(e.disabled||e.readOnly)return JSON.stringify({ok:false,reason:'Input is disabled or read-only'});if(tag!=='input'&&tag!=='textarea'&&!e.isContentEditable)return JSON.stringify({ok:false,reason:'Target is not an editable text field'});var r=e.getBoundingClientRect();if(!r.width||!r.height||getComputedStyle(e).visibility==='hidden'||getComputedStyle(e).display==='none')return JSON.stringify({ok:false,reason:'Input is not visible'});if(e.isContentEditable)e.textContent=v;else{var p=Object.getPrototypeOf(e),dsc=Object.getOwnPropertyDescriptor(p,'value');if(dsc&&dsc.set)dsc.set.call(e,v);else e.value=v;}e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));return JSON.stringify({ok:true,reason:'Entered text into '+tag});})()";
                evaluateResult(browser, script, callback);
                return;
            }
            if ("find_text".equals(type)) {
                String value = action.optString("text", "").trim();
                if (value.isEmpty() || value.length() > 300) {
                    callback.onComplete("Provide the text to find.");
                    return;
                }
                String valueB64 = Base64.encodeToString(value.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
                browser.evaluateJavascript(
                        "(function(){try{var s=atob(" + JSONObject.quote(valueB64) + "),p='';for(var i=0;i<s.length;i++){var h=s.charCodeAt(i).toString(16);p+='%'+('0'+h).slice(-2);}return JSON.stringify({found:window.find(decodeURIComponent(p))});}catch(e){return JSON.stringify({found:false});}})()",
                        new ValueCallback<String>() {
                            @Override public void onReceiveValue(String result) {
                                callback.onComplete("Page text search: " + (result != null && result.contains("true") ? "found a match." : "no match found."));
                            }
                        });
                return;
            }
            if ("done".equals(type)) {
                callback.onComplete(action.optString("message", "Task finished."));
                return;
            }
            if ("ask_user".equals(type)) {
                callback.onComplete("The agent needs your input: " + action.optString("message", "Please review the page."));
                return;
            }
            callback.onComplete("Unsupported agent action: " + type);
        } catch (Exception e) {
            callback.onComplete("Action failed: " + e.getMessage());
        }
    }

    public static String safeWebUrl(String input) {
        if (input == null) return null;
        String value = input.trim();
        if (value.isEmpty() || value.length() > 2048) return null;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isISOControl(ch) || Character.isWhitespace(ch)) return null;
        }
        if (!hasHttpScheme(value)) {
            if (value.indexOf("://") >= 0) return null;
            Uri candidate = Uri.parse("https://" + value);
            String candidateHost = candidate.getHost();
            if (!isDnsHostname(candidateHost) || candidate.getUserInfo() != null
                    || candidate.getPort() < -1 || candidate.getPort() > 65535) return null;
            value = "https://" + value;
        }
        try {
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            int port = uri.getPort();
            if (host == null || host.isEmpty() || uri.getUserInfo() != null || port < -1 || port > 65535) return null;
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) return null;
            return uri.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean hasHttpScheme(String value) {
        return value != null && (value.regionMatches(true, 0, "http://", 0, 7)
                || value.regionMatches(true, 0, "https://", 0, 8));
    }

    public static boolean looksLikeWebAddress(String value) {
        if (value == null || value.isEmpty() || value.length() > 2048) return false;
        String candidate = "https://" + value;
        for (int i = 0; i < candidate.length(); i++) {
            if (Character.isISOControl(candidate.charAt(i)) || Character.isWhitespace(candidate.charAt(i))) return false;
        }
        Uri uri = Uri.parse(candidate);
        return isDnsHostname(uri.getHost()) && uri.getUserInfo() == null
                && uri.getPort() >= -1 && uri.getPort() <= 65535;
    }

    private static boolean isDnsHostname(String host) {
        if (host == null || host.length() < 4 || host.length() > 253 || host.indexOf('.') < 1) return false;
        int labelStart = 0;
        for (int i = 0; i <= host.length(); i++) {
            if (i == host.length() || host.charAt(i) == '.') {
                int length = i - labelStart;
                if (length < 1 || length > 63 || host.charAt(labelStart) == '-'
                        || host.charAt(i - 1) == '-') return false;
                if (i == host.length() && length < 2) return false;
                labelStart = i + 1;
                continue;
            }
            char ch = host.charAt(i);
            if (!((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-')) return false;
        }
        return true;
    }

    private static void evaluateResult(WebView browser, String script, final Callback callback) {
        browser.evaluateJavascript(script, new ValueCallback<String>() {
            @Override public void onReceiveValue(String value) {
                try {
                    Object decoded = new JSONTokener(value == null ? "null" : value).nextValue();
                    JSONObject result = new JSONObject(decoded instanceof String ? (String) decoded : String.valueOf(decoded));
                    callback.onComplete(result.optString("reason", "Action completed."));
                } catch (Exception e) {
                    callback.onComplete("Page action returned an unreadable result.");
                }
            }
        });
    }
}
