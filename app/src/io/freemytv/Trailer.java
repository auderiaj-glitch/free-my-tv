package io.freemytv;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.regex.Pattern;

/**
 * The muted YouTube trailer on top of the home screen (YouTube's own embedded player in a WebView). The WebView exists
 * only while a trailer plays: it is by far the heaviest thing on the home screen.
 */
final class Trailer {
    /** Not with less free memory than this: the player would push the apps behind, or the home screen, out. */
    private static final long MIN_FREE = 300L << 20;
    /** The page's address: YouTube's embeds ask who is embedding them. */
    private static final String ORIGIN = "https://io.freemytv";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    private final ViewGroup parent;
    private final View above;   // the trailer goes right over this layer, under the drawer and the other sheets
    private WebView web;

    Trailer(ViewGroup parent, View above) {
        this.parent = parent;
        this.above = above;
    }

    private static boolean roomFor(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return false;
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(m);
        boolean room = !m.lowMemory && m.availMem >= MIN_FREE;
        AppLog.w("trailer: " + (m.availMem >> 20) + " MB free" + (room ? "" : ", not enough"));
        return room;
    }

    void play(String videoId, int left, int top, int width, int height) {
        stop();
        if (videoId == null || !ID.matcher(videoId).matches() || !roomFor(parent.getContext())) return;
        try {
            final WebView v = new WebView(parent.getContext());
            v.setBackgroundColor(Color.BLACK);
            v.setFocusable(false);
            v.setFocusableInTouchMode(false);
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            v.setAlpha(0.01f);   // the photo stays until the video really plays
            WebSettings s = v.getSettings();
            s.setJavaScriptEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            v.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    return request.isForMainFrame();   // the page never leaves
                }

                @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                    if (view == web) stop();   // unanswered, this would take the home screen down with it
                    return true;
                }
            });
            // The page reports through its title: no Java object is handed to it.
            v.setWebChromeClient(new WebChromeClient() {
                @Override public void onReceivedTitle(WebView view, String title) {
                    if (view != web) return;
                    if (title != null && (title.equals("play") || title.startsWith("stop"))) AppLog.w("trailer: " + title);
                    if ("play".equals(title)) view.animate().alpha(1).setDuration(300);
                    else if (title != null && title.startsWith("stop")) view.post(() -> { if (view == web) stop(); });
                }
            });
            web = v;
            parent.addView(v, parent.indexOfChild(above) + 1);
            v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            v.layout(left, top, left + width, top + height);
            v.loadDataWithBaseURL(ORIGIN, page(videoId), "text/html", "utf-8", null);
        } catch (RuntimeException e) {   // no WebView on this TV, or it is being updated
            AppLog.w("trailer: " + e.getClass().getSimpleName());
            stop();
        }
    }

    /** After a layout pass of the parent, which doesn't know about this child. */
    void relayout() {
        if (web != null) web.layout(web.getLeft(), web.getTop(), web.getRight(), web.getBottom());
    }

    void stop() {
        WebView v = web;
        if (v == null) return;
        web = null;
        v.animate().cancel();
        parent.removeView(v);
        v.destroy();
    }

    private static String page(String id) {
        return "<!DOCTYPE html><meta name=viewport content='width=device-width'>"
                + "<style>html,body,iframe{margin:0;width:100%;height:100%;border:0;background:#000;overflow:hidden}</style>"
                + "<div id=p></div><script src='https://www.youtube.com/iframe_api'></script><script>"
                + "function onYouTubeIframeAPIReady(){new YT.Player('p',{videoId:'" + id + "',width:'100%',height:'100%',"
                + "playerVars:{autoplay:1,mute:1,controls:0,rel:0,playsinline:1,fs:0,disablekb:1,origin:'" + ORIGIN + "'},"
                + "events:{onReady:function(e){e.target.mute();e.target.playVideo()},"
                + "onStateChange:function(e){if(e.data==1)document.title='play';if(e.data==0)document.title='stop'},"
                + "onError:function(e){document.title='stop, player error '+e.data}}})}</script>";
    }
}
