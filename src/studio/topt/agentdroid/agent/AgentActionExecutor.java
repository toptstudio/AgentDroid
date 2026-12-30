package studio.topt.agentdroid.agent;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.ValueCallback;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.Locale;

public final class AgentActionExecutor {
    private static final long DOM_ACTION_TIMEOUT_MS = 8000L;
    private static final String DOM_ACTION_BRIDGE_SCRIPT =
            "(function(){"
            + "if(window.__agentDroidDomActionBridge)return true;"
            + "Object.defineProperty(window,'__agentDroidDomActionBridge',{value:true});"
            + "window.addEventListener('message',function(event){"
            + "if(event.data!=='agentdroid-dom-action-v1'||!event.ports||event.ports.length!==1)return;"
            + "var port=event.ports[0];"
            + "port.onmessage=function(message){"
            + "var result={ok:false,reason:'Unsupported browser action'};"
            + "try{var action=JSON.parse(message.data),target,control,tag,inputType,name,autocomplete,rect,label,details;"
            + "if(action.action==='click'){"
            + "try{target=document.querySelector(action.selector);}catch(error){result.reason='Invalid CSS selector';}"
            + "if(!target&&result.reason==='Unsupported browser action')result.reason='Element not found';"
            + "if(target){control=target.closest('button,a,[role=button],[role=link],input[type=button],input[type=submit]')||target;"
            + "label=((control.innerText||'')+' '+(control.value||'')+' '+(control.getAttribute('aria-label')||'')+' '+(control.title||'')+' '+(target.title||'')+' '+(target.getAttribute('aria-label')||'')).trim();"
            + "tag=(control.tagName||'').toLowerCase();inputType=(control.getAttribute('type')||'').toLowerCase();"
            + "details=((control.getAttribute('name')||'')+' '+(control.getAttribute('href')||'')+' '+label).toLowerCase();"
            + "if(tag==='input'&&(inputType==='submit'||inputType==='image'||inputType==='reset'))result={ok:false,blocked:true,reason:'Form submission controls must be used manually.'};"
            + "else if(tag==='button'&&(inputType==='submit'||(!inputType&&control.closest('form'))))result={ok:false,blocked:true,reason:'Form submission controls must be used manually.'};"
            + "else if(/\\b(pay|payment|purchase|buy|place order|delete|remove|send|submit|transfer|checkout|publish|post|confirm|approve|accept|authorize|grant|revoke|disconnect|unsubscribe|cancel|reset|verify|sign out|log out|change password|delete account|close account|block|unblock)\\b/.test(details))result={ok:false,blocked:true,reason:'This looks like a consequential action. Complete it manually after reviewing the page.'};"
            + "else if(control.disabled||control.getAttribute('aria-disabled')==='true'||target.disabled||target.getAttribute('aria-disabled')==='true')result={ok:false,reason:'Element is disabled'};"
            + "else{rect=control.getBoundingClientRect();if(!rect.width||!rect.height||getComputedStyle(control).visibility==='hidden'||getComputedStyle(control).display==='none')result={ok:false,reason:'Element is not visible'};"
            + "else{control.click();result={ok:true,reason:'Clicked '+(label.slice(0,120)||tag)};}}}}"
            + "else if(action.action==='type'){"
            + "try{target=document.querySelector(action.selector);}catch(error){result.reason='Invalid CSS selector';}"
            + "if(!target&&result.reason==='Unsupported browser action')result.reason='Element not found';"
            + "if(target){tag=target.tagName.toLowerCase();inputType=(target.getAttribute('type')||'').toLowerCase();"
            + "name=(target.getAttribute('name')||'').toLowerCase();autocomplete=(target.getAttribute('autocomplete')||'').toLowerCase();"
            + "if(inputType==='password'||inputType==='file'||inputType==='hidden'||/pass|credit|card|cvv|cvc|otp|one.?time|verification.?code|security.?code|token|secret|api.?key|auth|ssn|social.?security|iban|routing|account.?number|cc.?/.test(name+' '+autocomplete+' '+inputType))result={ok:false,blocked:true,reason:'Sensitive or file inputs must be handled manually.'};"
            + "else if(target.disabled||target.readOnly)result={ok:false,reason:'Input is disabled or read-only'};"
            + "else if(tag!=='input'&&tag!=='textarea'&&!target.isContentEditable)result={ok:false,reason:'Target is not an editable text field'};"
            + "else{rect=target.getBoundingClientRect();if(!rect.width||!rect.height||getComputedStyle(target).visibility==='hidden'||getComputedStyle(target).display==='none')result={ok:false,reason:'Input is not visible'};"
            + "else{if(target.isContentEditable)target.textContent=action.text;else{var prototype=Object.getPrototypeOf(target),descriptor=Object.getOwnPropertyDescriptor(prototype,'value');"
            + "if(descriptor&&descriptor.set)descriptor.set.call(target,action.text);else target.value=action.text;}"
            + "target.dispatchEvent(new Event('input',{bubbles:true}));target.dispatchEvent(new Event('change',{bubbles:true}));"
            + "result={ok:true,reason:'Entered text into '+tag};}}}}"
            + "else if(action.action==='find_text'){var found=window.find(action.text);result={ok:true,reason:'Page text search: '+(found?'found a match.':'no match found.')};}"
            + "}catch(error){result={ok:false,reason:'Page action failed.'};}"
            + "try{port.postMessage(JSON.stringify(result));}catch(error){}"
            + "};port.start();"
            + "});return true;})()";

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
                browser.scrollBy(0, delta);
                callback.onComplete("Scrolled the page.");
                return;
            }
            if ("click".equals(type)) {
                String selector = action.optString("selector", "").trim();
                if (selector.isEmpty() || selector.length() > 360) {
                    callback.onComplete("A valid CSS selector is required for a click action.");
                    return;
                }
                dispatchDomAction(browser, "click", selector, "", callback);
                return;
            }
            if ("type".equals(type)) {
                String selector = action.optString("selector", "").trim();
                String text = action.optString("text", "");
                if (selector.isEmpty() || selector.length() > 360 || text.length() > 4000) {
                    callback.onComplete("A valid selector and shorter text are required.");
                    return;
                }
                dispatchDomAction(browser, "type", selector, text, callback);
                return;
            }
            if ("find_text".equals(type)) {
                String value = action.optString("text", "").trim();
                if (value.isEmpty() || value.length() > 300) {
                    callback.onComplete("Provide the text to find.");
                    return;
                }
                dispatchDomAction(browser, "find_text", "", value, callback);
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

    private static Uri securePageOrigin(WebView browser) {
        String currentUrl = browser.getUrl();
        if (currentUrl == null || currentUrl.isEmpty()) return null;
        Uri page = Uri.parse(currentUrl);
        String scheme = page.getScheme();
        String host = page.getHost();
        int port = page.getPort();
        if (!"https".equalsIgnoreCase(scheme) || host == null || host.isEmpty()
                || page.getUserInfo() != null || port < -1 || port > 65535) return null;
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (normalizedHost.indexOf(':') >= 0 && !normalizedHost.startsWith("[")) {
            normalizedHost = "[" + normalizedHost + "]";
        }
        String origin = "https://" + normalizedHost;
        if (port != -1 && port != 443) origin += ":" + port;
        return Uri.parse(origin);
    }

    private static void dispatchDomAction(final WebView browser, String actionName,
                                          String selector, String text, final Callback callback) {
        final String initialUrl = browser.getUrl();
        final Uri targetOrigin = securePageOrigin(browser);
        if (targetOrigin == null) {
            callback.onComplete("Page actions require a secure HTTPS page with a valid origin.");
            return;
        }

        final JSONObject payload = new JSONObject();
        try {
            payload.put("action", actionName);
            payload.put("selector", selector == null ? "" : selector);
            payload.put("text", text == null ? "" : text);
        } catch (Exception error) {
            callback.onComplete("Could not prepare the page action.");
            return;
        }

        browser.evaluateJavascript(DOM_ACTION_BRIDGE_SCRIPT, new ValueCallback<String>() {
            @Override public void onReceiveValue(String installed) {
                if (!"true".equals(installed)) {
                    callback.onComplete("The page could not initialize the secure action channel.");
                    return;
                }
                if (!initialUrl.equals(browser.getUrl()) || !targetOrigin.equals(securePageOrigin(browser))) {
                    callback.onComplete("The page changed before the action could be sent. Retry on the current page.");
                    return;
                }

                final WebMessagePort[] channel;
                try {
                    channel = browser.createWebMessageChannel();
                } catch (Exception error) {
                    callback.onComplete("This WebView could not create a page-message channel.");
                    return;
                }
                final WebMessagePort nativePort = channel[0];
                final Handler handler = new Handler(Looper.getMainLooper());
                final boolean[] completed = new boolean[]{false};
                final Runnable timeout = new Runnable() {
                    @Override public void run() {
                        if (completed[0]) return;
                        completed[0] = true;
                        nativePort.close();
                        callback.onComplete("The page did not respond to the browser action.");
                    }
                };

                nativePort.setWebMessageCallback(new WebMessagePort.WebMessageCallback() {
                    @Override public void onMessage(WebMessagePort port, WebMessage message) {
                        if (completed[0]) return;
                        completed[0] = true;
                        handler.removeCallbacks(timeout);
                        String response = message == null ? "" : message.getData();
                        port.close();
                        try {
                            JSONObject result = new JSONObject(response);
                            callback.onComplete(result.optString("reason", "Page action completed."));
                        } catch (Exception error) {
                            callback.onComplete("Page action returned an unreadable result.");
                        }
                    }
                });

                handler.postDelayed(timeout, DOM_ACTION_TIMEOUT_MS);
                try {
                    browser.postWebMessage(
                            new WebMessage("agentdroid-dom-action-v1", new WebMessagePort[]{channel[1]}),
                            targetOrigin);
                    if (!initialUrl.equals(browser.getUrl()) || !targetOrigin.equals(securePageOrigin(browser))) {
                        throw new IllegalStateException("The page changed before the action was delivered.");
                    }
                    nativePort.postMessage(new WebMessage(payload.toString()));
                } catch (Exception error) {
                    if (!completed[0]) {
                        completed[0] = true;
                        handler.removeCallbacks(timeout);
                        nativePort.close();
                        try { channel[1].close(); } catch (Exception ignored) { }
                        callback.onComplete("Could not send the page action: " + error.getMessage());
                    }
                }
            }
        });
    }
}
