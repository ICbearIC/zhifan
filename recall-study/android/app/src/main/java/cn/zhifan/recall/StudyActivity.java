package cn.zhifan.recall;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline app. Only the packaged study site lives at this private WebView origin. */
public final class StudyActivity extends Activity {
    // Fixed local origin keeps IndexedDB and progress available across releases.
    private static final String ASSETS = "https://appassets.androidplatform.net/";
    private static final String HOME = ASSETS + "index.html";
    private static final String THEME_KEY = "appearance";
    private static final int OPEN = 10, SAVE = 11;
    private WebView web;
    private ValueCallback<Uri[]> pendingRead;
    private String pendingWrite;
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Apply the saved palette to the activity before starting WebView.
        int background=applyWindowAppearance(getPreferences(MODE_PRIVATE).getString(THEME_KEY,"ice"));
        web = new WebView(this);
        web.setBackgroundColor(background);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req){
                return !HOME.equals(req.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                String url=req.getUrl().toString();
                if(url.startsWith(ASSETS) && url.substring(ASSETS.length()).matches("[a-zA-Z0-9_-]+\\.(html|css|js|png|svg|jpg)")){
                    String name=url.substring(ASSETS.length());
                    String mime=name.endsWith(".html")?"text/html":name.endsWith(".js")?"application/javascript":
                        name.endsWith(".css")?"text/css":name.endsWith(".png")?"image/png":
                        name.endsWith(".jpg")?"image/jpeg":"image/svg+xml";
                    try{
                        return new WebResourceResponse(mime,mime.startsWith("image/")?null:"UTF-8",
                            getAssets().open("study/"+name));
                    }catch(IOException e){
                        android.util.Log.e("Zhifan","Missing packaged asset: "+name,e);
                        return new WebResourceResponse("text/plain","UTF-8",404,"Not Found",null,
                            new ByteArrayInputStream(new byte[0]));
                    }
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,
                    new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> result,FileChooserParams params){
                if(pendingRead!=null)pendingRead.onReceiveValue(null);
                pendingRead=result;
                Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE?"image/*":"*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try{ startActivityForResult(i,OPEN); }
                catch(RuntimeException e){pendingRead=null;result.onReceiveValue(null);message("无法打开系统文件选择器");}
                return true;
            }
        });
        web.addJavascriptInterface(new Exports(),"ZhifanHost");
        setContentView(web);
        web.loadUrl(HOME);
    }

    private int applyWindowAppearance(String theme){
        boolean night="night".equals(theme);
        int color=night?0xFF080809:"paper".equals(theme)?0xFFF8F5EE:0xFFF5F5F7;
        Window window=getWindow();
        window.setBackgroundDrawable(new ColorDrawable(color));
        window.setStatusBarColor(color);
        window.setNavigationBarColor(color);
        if(Build.VERSION.SDK_INT>=28)window.setNavigationBarDividerColor(color);
        View decor=window.getDecorView();
        if(Build.VERSION.SDK_INT>=30){
            WindowInsetsController controller=window.getInsetsController();
            if(controller!=null){
                int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(night?0:mask,mask);
                return color;
            }
        }
        int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags=decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(night?(flags&~mask):(flags|mask));
        return color;
    }

    private void message(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private final class Exports {
        @JavascriptInterface public void setAppearance(String theme){
            if(!"ice".equals(theme)&&!"paper".equals(theme)&&!"night".equals(theme))return;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!HOME.equals(web.getUrl()))return;
                web.setBackgroundColor(applyWindowAppearance(theme));
                getPreferences(MODE_PRIVATE).edit().putString(THEME_KEY,theme).apply();
            });
        }
        @JavascriptInterface public void copyStudyText(String text){
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!HOME.equals(web.getUrl())||text==null||text.length()>16384)return;
                try{
                    android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("知返制题指令",text));
                    message("已复制，可粘贴到 AI 对话");
                }catch(RuntimeException e){message("复制失败，请展开提示词后长按复制");}
            });
        }
        @JavascriptInterface public void saveJson(String filename,String data){
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!HOME.equals(web.getUrl())||pendingWrite!=null)return;
                if(data==null||data.length()>48*1024*1024||filename==null||!filename.matches("[a-zA-Z0-9_\\-知返题库模板]+\\.json")){
                    message("备份名称或大小不符合要求");return;
                }
                pendingWrite=data;
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,filename);
                try{ startActivityForResult(i,SAVE); }
                catch(RuntimeException e){pendingWrite=null;message("无法打开保存位置");}
            });
        }
    }
    @Override protected void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        Uri uri=result==RESULT_OK&&intent!=null?intent.getData():null;
        if(uri!=null&&!"content".equals(uri.getScheme()))uri=null;
        if(code==OPEN&&pendingRead!=null){
            ValueCallback<Uri[]> callback=pendingRead;
            pendingRead=null;
            if(result==RESULT_OK && intent!=null && intent.getClipData()!=null){
                android.content.ClipData clip=intent.getClipData();
                java.util.ArrayList<Uri> selected=new java.util.ArrayList<>();
                for(int i=0;i<clip.getItemCount();i++){
                    Uri picked=clip.getItemAt(i).getUri();
                    if(picked!=null&&"content".equals(picked.getScheme()))selected.add(picked);
                }
                callback.onReceiveValue(selected.isEmpty()?null:selected.toArray(new Uri[0]));
            }else callback.onReceiveValue(uri==null?null:new Uri[]{uri});
        }else if(code==SAVE){
            final String text=pendingWrite;
            pendingWrite=null;
            if(uri==null)return;
            if(text==null){message("页面已重载，请重新导出");return;}
            final Uri location=uri;
            io.execute(()->{
                try(OutputStream stream=getContentResolver().openOutputStream(location,"wt")){
                    if(stream==null)throw new IOException();
                    stream.write(text.getBytes(StandardCharsets.UTF_8));
                }catch(IOException|RuntimeException e){runOnUiThread(()->message("保存失败，请检查可用空间或更换目录"));return;}
                runOnUiThread(()->message("已保存 JSON 文件"));
            });
        }
    }
    @Override public void onBackPressed(){
        web.evaluateJavascript("typeof window.zhifanBack==='function' && window.zhifanBack()",result->{
            if(!"true".equals(result))finish();
        });
    }
    @Override protected void onDestroy(){
        if(pendingRead!=null)pendingRead.onReceiveValue(null);
        if(web.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup)web.getParent()).removeView(web);
        web.removeJavascriptInterface("ZhifanHost");
        web.destroy();io.shutdown();
        super.onDestroy();
    }
}
