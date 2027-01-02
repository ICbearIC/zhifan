package cn.zhifan.nativeapp;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.UTF_8;
import static cn.zhifan.nativeapp.MainActivity.*;

final class FilesHub {
    static final int IMPORT=111,RECORDS=112,BIND=113,EXPORT=114,PROGRESS=115,TEMPLATE=116,AI_TEXT=117,AI_IMAGES=118,AI_PDF=119,AI_EXPORT_PDF=120;
    static final int MB=1024*1024;
    final MainActivity a;
    final Photos images;
    final AiMaker ai;
    String bundledId,bundledTitle;
    private JSONObject preview;
    private boolean appending;
    private int added;
    private String importNotice="";
    private String exportTargetId;
    private LinearLayout banksClipBanner;
    FilesHub(MainActivity a){this.a=a;images=new Photos(a);ai=new AiMaker(a);}
    void onWindowFocus(){
        if(banksClipBanner!=null&&banksClipBanner.isAttachedToWindow())ai.refreshClipBanner(banksClipBanner);
        ai.onWindowFocus();
    }
    List<String> photoIds(JSONObject q,boolean question){return images.ids(q,question);}
    void photos(JSONObject q,boolean question){images.show(q,question);}
    static byte[] read(InputStream stream,int mb) throws Exception{
        if(stream==null)throw new IOException("无法打开所选文件");
        try(InputStream input=stream;ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];int n;
            while((n=input.read(buf))!=-1){
                if(bytes.size()+n>mb*MB)throw new IOException("文件超出 "+mb+" MiB 限制");
                bytes.write(buf,0,n);
            }
            return bytes.toByteArray();
        }
    }
    String asset(String file)throws Exception{return new String(read(a.getAssets().open(file),48),UTF_8);}
    void copy(String text){
        ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("知返",text));a.toast("已复制");
    }
    <T> void work(Callable<T> background,Consumer<T> success){
        work(GlassSheet.busy(a),background,success);
    }
    <T> void work(Dialog busy,Callable<T> background,Consumer<T> success){
        Runnable show=()->{if(busy!=null&&!a.isFinishing()&&!a.isDestroyed())busy.show();};
        View decor=a.getWindow().getDecorView();
        if(busy!=null)decor.postDelayed(show,260);
        a.worker.execute(()->{
            T result=null;Throwable error=null;
            try{result=background.call();}catch(Exception|OutOfMemoryError ex){error=ex;}
            final T value=result;final Throwable issue=error;
            a.runOnUiThread(()->{
                if(busy!=null){decor.removeCallbacks(show);if(busy.isShowing())busy.dismiss();}
                if(a.isFinishing()||a.isDestroyed())return;
                if(issue==null){success.accept(value);return;}
                a.finishSplash();
                String detail=issue.getMessage();
                if(issue instanceof OutOfMemoryError)detail="图片过多，请压缩图片后分批导入。";
                final String message=detail==null?"无法处理文件，请核对内容。":detail.substring(0,Math.min(detail.length(),400));
                GlassSheet d=new GlassSheet(a).setTitle("操作未完成").setMessage(message).setPositiveButton("知道了",null);
                if(a.bank==null&&bundledId!=null)d.setNeutralButton("打开内置题库",(v,w)->load(""));
                else if(issue instanceof IllegalArgumentException)d.setNeutralButton("复制纠错话术发给 AI",(v,w)->{
                    copy("刚才生成的题库导入失败，原因：「"+message+"」。请按原格式修正并重新输出完整合法 JSON（如果上次因为太长被截断，请本批只出 10 题并在「进度」写明下一批起点），不要写解释或多余文字。");
                    a.toast("已复制纠错话术，原样发给 AI 即可");
                });
                d.show();
            });
        });
    }
    static boolean isValidCourseId(String id){
        return id!=null&&id.matches("[A-Za-z][a-zA-Z0-9_-]{0,127}");
    }
    static AtomicFile bankFile(Context ctx,String id){
        if(!isValidCourseId(id))throw new IllegalArgumentException("课程 ID 无效");
        return new AtomicFile(new File(ctx.getFilesDir(),"bank-"+id+".json"));
    }
    static File imageDir(Context ctx,String courseId){
        if(!isValidCourseId(courseId))throw new IllegalArgumentException("课程 ID 无效");
        return new File(new File(ctx.getFilesDir(),"bank-images"),courseId);
    }
    static File imageFile(Context ctx,String courseId,String imageId){
        if(!BankIO.isValidImageId(imageId))throw new IllegalArgumentException("图片 ID 无效");
        return new File(imageDir(ctx,courseId),imageId+".bin");
    }
    static void deleteDir(File dir){
        if(dir==null||!dir.exists())return;
        File[] children=dir.listFiles();
        if(children!=null)for(File child:children)deleteDir(child);
        dir.delete();
    }
    private static void writeJsonAtomic(AtomicFile store,JSONObject data)throws Exception{
        FileOutputStream output=store.startWrite();
        try{
            BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(output,UTF_8),65536);
            writer.write(data.toString());
            writer.flush();
            store.finishWrite(output);
        }catch(Exception e){
            store.failWrite(output);
            throw e;
        }
    }
    static long splitImageEncodedBytes(Context ctx,JSONObject bank){
        JSONObject index=bank==null?null:bank.optJSONObject("imageIndex");
        if(index==null||index.length()==0)return 0L;
        String id=bank.optString("id");
        if(!isValidCourseId(id))return 0L;
        JSONObject inline=bank.optJSONObject("images");
        long total=0L;
        for(Iterator<String> it=index.keys();it.hasNext();){
            String imgId=it.next();
            if(!BankIO.isValidImageId(imgId)||(inline!=null&&inline.has(imgId)))continue;
            File f=imageFile(ctx,id,imgId);
            if(f.isFile())total+=((f.length()+2L)/3L)*4L+imgId.length()+40L;
        }
        return total;
    }
    /** Writes lean bank JSON without imageIndex and without touching bank-images/<id>/. */
    static JSONObject saveLocalBankMetadataOnly(Context ctx,JSONObject data)throws Exception{
        String id=data.optString("id");
        if(!isValidCourseId(id))throw new IllegalArgumentException("课程 ID 无效");
        BankIO.checkSize(data,0L);
        JSONObject lean=new JSONObject();
        for(Iterator<String> it=data.keys();it.hasNext();){
            String key=it.next();
            if("images".equals(key)||"imageIndex".equals(key)||"photoSet".equals(key))continue;
            lean.put(key,data.get(key));
        }
        writeJsonAtomic(bankFile(ctx,id),lean);
        return lean;
    }
    /** Stores text metadata in bank-<id>.json and decoded image binaries under bank-images/<id>/*.bin. */
    static JSONObject saveLocalBank(Context ctx,JSONObject data)throws Exception{
        String id=data.optString("id");
        if(!isValidCourseId(id))throw new IllegalArgumentException("课程 ID 无效");
        BankIO.checkSize(data,splitImageEncodedBytes(ctx,data));
        JSONObject nextIndex=new JSONObject();
        File dir=imageDir(ctx,id);
        JSONObject prevIndex=data.optJSONObject("imageIndex");
        if(prevIndex!=null){
            for(Iterator<String> it=prevIndex.keys();it.hasNext();){
                String imgId=it.next();
                if(!BankIO.isValidImageId(imgId))continue;
                if(imageFile(ctx,id,imgId).isFile()){
                    nextIndex.put(imgId,prevIndex.optString(imgId,"image/jpeg"));
                }
            }
        }
        JSONObject embedded=data.optJSONObject("images");
        if(embedded!=null&&embedded.length()>0){
            if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法创建题库图片目录");
            for(Iterator<String> it=embedded.keys();it.hasNext();){
                String imgId=it.next();
                if(!BankIO.isValidImageId(imgId))throw new IllegalArgumentException("图片编号不合法");
                String dataUrl=embedded.getString(imgId);
                String mime=BankIO.imageMime(dataUrl);
                byte[] raw=Base64.getDecoder().decode(dataUrl.substring(dataUrl.indexOf(',')+1));
                AtomicFile imgStore=new AtomicFile(imageFile(ctx,id,imgId));
                FileOutputStream imgOut=imgStore.startWrite();
                try{
                    imgOut.write(raw);
                    imgStore.finishWrite(imgOut);
                }catch(Exception e){
                    imgStore.failWrite(imgOut);
                    throw e;
                }
                nextIndex.put(imgId,mime);
            }
        }
        JSONObject lean=new JSONObject();
        for(Iterator<String> it=data.keys();it.hasNext();){
            String key=it.next();
            if("images".equals(key)||"imageIndex".equals(key)||"photoSet".equals(key))continue;
            lean.put(key,data.get(key));
        }
        if(nextIndex.length()>0)lean.put("imageIndex",nextIndex);
        writeJsonAtomic(bankFile(ctx,id),lean);
        if(nextIndex.length()==0){
            deleteDir(dir);
        }else if(dir.isDirectory()){
            File[] files=dir.listFiles();
            if(files!=null)for(File f:files){
                String name=f.getName();
                if(!name.endsWith(".bin")){f.delete();continue;}
                String imgId=name.substring(0,name.length()-4);
                if(!nextIndex.has(imgId))f.delete();
            }
        }
        return lean;
    }
    /** Reads bank metadata. Legacy monolithic banks containing Base64 "images" migrate once when requested. */
    static JSONObject readLocalBank(Context ctx,String courseId,boolean migrateLegacy)throws Exception{
        if(!isValidCourseId(courseId))return null;
        AtomicFile store=bankFile(ctx,courseId);
        File base=store.getBaseFile();
        File bak=new File(base.getPath()+".bak");
        if(!base.isFile()&&!bak.isFile())return null;
        byte[] raw=read(store.openRead(),48);
        String text=new String(raw,UTF_8);raw=null;
        JSONObject data=new JSONObject(text);text=null;
        if(data.has("images")){
            if(migrateLegacy)return saveLocalBank(ctx,data);
            data.remove("images");
        }
        return data;
    }
    static final String PREF_BUILTIN_HIDDEN="builtin.hidden";
    static boolean isBuiltinHidden(SharedPreferences appPrefs){
        return appPrefs!=null&&appPrefs.getBoolean(PREF_BUILTIN_HIDDEN,false);
    }
    static boolean hasOtherLocalCourse(SharedPreferences appPrefs,String bundledId){
        if(appPrefs==null)return false;
        for(String key:appPrefs.getAll().keySet()){
            if(!key.startsWith("course."))continue;
            String cand=key.substring(7);
            if(!cand.isEmpty()&&!cand.equals(bundledId))return true;
        }
        return false;
    }
    static String pickFallbackCourse(SharedPreferences appPrefs,String bundledId,String excludingId){
        TreeMap<String,?> keys=new TreeMap<>(appPrefs.getAll());
        for(String key:keys.keySet()){
            if(!key.startsWith("course."))continue;
            String cand=key.substring(7);
            if(!cand.isEmpty()&&!cand.equals(excludingId)&&!cand.equals(bundledId))return cand;
        }
        return bundledId==null?"":bundledId;
    }
    static boolean deleteLocalBank(Context ctx,String id,String bundledId,boolean clearProgress){
        if(!isValidCourseId(id))return false;
        SharedPreferences appPrefs=ctx.getSharedPreferences("app",Context.MODE_PRIVATE);
        if(id.equals(bundledId)){
            if(!hasOtherLocalCourse(appPrefs,bundledId))return false;
            appPrefs.edit().putBoolean(PREF_BUILTIN_HIDDEN,true).commit();
            if(clearProgress){
                ctx.getSharedPreferences("course-"+id,Context.MODE_PRIVATE).edit().clear().commit();
                ctx.deleteSharedPreferences("course-"+id);
            }
            return true;
        }
        bankFile(ctx,id).delete();
        deleteDir(imageDir(ctx,id));
        appPrefs.edit().remove("course."+id).commit();
        if(clearProgress){
            ctx.getSharedPreferences("course-"+id,Context.MODE_PRIVATE).edit().clear().commit();
            ctx.deleteSharedPreferences("course-"+id);
        }
        return true;
    }
    static boolean renameLocalBank(Context ctx,String id,String bundledId,String newTitle)throws Exception{
        String trimmed=newTitle==null?"":newTitle.trim();
        if(!isValidCourseId(id)||id.equals(bundledId)||trimmed.isEmpty())return false;
        SharedPreferences appPrefs=ctx.getSharedPreferences("app",Context.MODE_PRIVATE);
        if(!appPrefs.contains("course."+id))return false;
        JSONObject data=readLocalBank(ctx,id,true);
        if(data==null)return false;
        data.put("title",trimmed);
        writeJsonAtomic(bankFile(ctx,id),data);
        appPrefs.edit().putString("course."+id,trimmed).commit();
        return true;
    }
    AtomicFile file(String id){
        return bankFile(a,id);
    }
    JSONObject existing(String id)throws Exception{
        if(!isValidCourseId(id)||!a.prefs.contains("course."+id))return null;
        return readLocalBank(a,id,true);
    }
    JSONObject existingByAiTitle(String title)throws Exception{
        if(title==null)return null;
        String trimmed=title.trim();
        if(trimmed.isEmpty())return null;
        JSONObject byId=existing(BankIO.aiId(trimmed));
        if(byId!=null)return byId;
        Map<String,?> all=a.prefs.getAll();
        for(Map.Entry<String,?> e:all.entrySet()){
            String k=e.getKey();
            if(!k.startsWith("course."))continue;
            String id=k.substring(7);
            if(!id.startsWith("ai-"))continue;
            if(trimmed.equals(String.valueOf(e.getValue()))){
                JSONObject found=existing(id);
                if(found!=null)return found;
            }
        }
        return null;
    }
    static List<String> importExternalInbox(Context ctx,String bundledId){
        File dir=ctx.getExternalFilesDir("inbox");
        if(dir==null||!dir.isDirectory())return Collections.emptyList();
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().toLowerCase(Locale.ROOT).endsWith(".json"));
        if(files==null||files.length==0){
            File[] remain=dir.listFiles();
            if(remain==null||remain.length==0)dir.delete();
            return Collections.emptyList();
        }
        Arrays.sort(files,(x,y)->x.getName().compareTo(y.getName()));
        SharedPreferences appPrefs=ctx.getSharedPreferences("app",Context.MODE_PRIVATE);
        List<String> imported=new ArrayList<>();
        for(File f:files){
            try{
                byte[] raw=read(new FileInputStream(f),48);
                String text=new String(raw,UTF_8);raw=null;
                JSONObject data=BankIO.parse(text,null);text=null;
                data.remove("photoSet");
                String id=data.optString("id");
                if(!isValidCourseId(id)||id.equals(bundledId))continue;
                String title=data.optString("title");
                saveLocalBank(ctx,data);
                data=null;
                appPrefs.edit().putString("course."+id,title).commit();
                f.delete();
                imported.add(id);
            }catch(Exception|OutOfMemoryError ex){
                android.util.Log.w("ZhifanInbox","Import failed for "+f.getName()+": "+ex.getMessage());
            }
        }
        File[] remain=dir.listFiles();
        if(remain==null||remain.length==0)dir.delete();
        return imported;
    }
    void load(String id){
        load(id,false);
    }
    void load(String id,boolean silent){
        final String[] fallbackNotice={null};
        final Set<String> inboxIds=new HashSet<>();
        work(silent?null:GlassSheet.busy(a),()->{
            JSONObject builtin=null;
            if(bundledId==null||id.equals(bundledId)||id.isEmpty()){
                builtin=new JSONObject(asset("course.json"));bundledId=builtin.getString("id");bundledTitle=builtin.getString("title");
            }
            String targetId=id;
            List<String> inboxImported=importExternalInbox(a,bundledId);
            if(!inboxImported.isEmpty()){
                inboxIds.addAll(inboxImported);
                if(a.authStore!=null)for(String cid:inboxImported){a.authStore.markBankDirty(cid);a.authStore.setCloudExcluded(cid,false);}
                if(targetId.isEmpty()||targetId.equals(bundledId)){
                    targetId=inboxImported.contains("energy-storage")?"energy-storage":inboxImported.get(0);
                }
                fallbackNotice[0]="已自动导入 "+inboxImported.size()+" 套题库";
            }
            if(targetId.isEmpty()||targetId.equals(bundledId)){
                if(isBuiltinHidden(a.prefs)){
                    String altId=pickFallbackCourse(a.prefs,bundledId,bundledId);
                    if(!altId.isEmpty()&&!altId.equals(bundledId)){
                        try{
                            JSONObject alt=existing(altId);
                            if(alt!=null)return alt;
                        }catch(Exception ignored){}
                    }
                    a.prefs.edit().putBoolean(PREF_BUILTIN_HIDDEN,false).apply();
                    fallbackNotice[0]="已无其他题库，已恢复内置示例";
                }
                return builtin;
            }
            JSONObject data=null;
            try{data=existing(targetId);}catch(Exception ignored){}
            if(data!=null)return data;
            if(a.bank==null){
                TreeMap<String,?> keys=new TreeMap<>(a.prefs.getAll());
                for(String key:keys.keySet()){
                    if(!key.startsWith("course."))continue;
                    String cand=key.substring(7);
                    if(cand.equals(targetId)||cand.equals(bundledId))continue;
                    try{
                        JSONObject alt=existing(cand);
                        if(alt!=null){
                            fallbackNotice[0]="energy-storage".equals(targetId)?"储能题库已移出内置，可在「我的题库」导入使用":"原选题库已不存在，已自动切换";
                            return alt;
                        }
                    }catch(Exception ignored){}
                }
                if(builtin==null){
                    builtin=new JSONObject(asset("course.json"));bundledId=builtin.getString("id");bundledTitle=builtin.getString("title");
                }
                if(isBuiltinHidden(a.prefs))a.prefs.edit().putBoolean(PREF_BUILTIN_HIDDEN,false).apply();
                fallbackNotice[0]="energy-storage".equals(targetId)?"储能题库已移出内置，可在「我的题库」导入使用":"原选题库已不存在，已自动切换";
                return builtin;
            }
            throw new IOException("这份题库没有保存在本机。");
        },b->{
            a.prefs.edit().putString("selected",b.optString("id")).apply();
            a.activate(b,inboxIds.contains(b.optString("id")));
            if(fallbackNotice[0]!=null)a.toast(fallbackNotice[0]);
        });
    }
    void install(JSONObject data){
        String id=data.optString("id");
        if(id.equals(bundledId)){a.toast("请使用独立的课程 ID，内置示例保持原样");return;}
        work(()->saveLocalBank(a,data),lean->{
            a.prefs.edit().putString("course."+id,lean.optString("title")).putString("selected",id).apply();
            if(a.authStore!=null){a.authStore.markBankDirty(id);a.authStore.setCloudExcluded(id,false);}
            preview=null;importNotice="";a.activate(lean,true);a.toast("已导入 "+count(lean)+" 道题");
            if(a.syncEngine!=null)a.syncEngine.scheduleAutoSync(false);
        });
    }
    int count(JSONObject data){return data==null?0:arr(data,"cards").length()+arr(data,"quiz").length();}
    void parse(Callable<String> readData){
        parse(readData,null);
    }
    void parse(Callable<String> readData,View confirmation){
        work(()->{
            String text=readData.call();String title=BankIO.aiTitle(text);
            JSONObject existing=title==null?null:existingByAiTitle(title);
            JSONObject data=BankIO.parse(text,existing);
            data.remove("photoSet");
            if(data.optString("id").equals(bundledId)){
                data.put("id",("copy-"+bundledId).substring(0,Math.min(128,5+bundledId.length())));
                data.put("title",data.optString("title")+" · 导入版");
            }
            appending=existing!=null;added=count(data)-count(existing);importNotice="";return data;
        },data->{preview=data;showImport(confirmation);});
    }
    void showMerged(JSONObject data,boolean isAppending,int addedCount,String notice,View confirmation){
        preview=data;
        appending=isAppending;
        added=addedCount;
        importNotice=notice==null?"":notice.trim();
        showImport(confirmation);
    }
    void showImport(){showImport(null);}
    private void showImport(View confirmation){
        JSONObject b=preview;if(b==null)return;
        Ui u=a.u;
        boolean replacement=!appending&&a.prefs.contains("course."+b.optString("id"));
        LinearLayout l=u.col();u.pad(l,6,6,6,14);
        TextView title=u.text(b.optString("title"),20,u.ink,true);
        if(confirmation!=null&&added>0){
            LinearLayout heading=u.row();
            heading.addView(confirmation,u.dp(30),u.dp(30));
            heading.addView(u.space(6));u.weight(heading,title);l.addView(heading);
        }else l.addView(title);
        l.addView(u.gap(6));
        l.addView(u.text(arr(b,"topics").length()+" 章  ·  "+count(b)+" 题  ·  "+BankIO.imageCount(b)+" 张图片",14,u.muted,false));
        if(importNotice!=null&&!importNotice.isEmpty()){
            l.addView(u.gap(10));l.addView(u.text(importNotice,14,u.amber,false));
        }
        if(replacement||appending){
            l.addView(u.gap(10));l.addView(u.text(replacement?"将替换同 ID 题库，保留相同题号的进度。请先确认已备份。":"追加 "+added+" 题，已跳过重复题。",14,replacement?u.red:u.green,false));
        }
        if(!b.optString("aiProgress").isEmpty()){l.addView(u.gap(10));l.addView(u.text(b.optString("aiProgress"),14,u.muted,false));}
        List<String> missing=BankIO.missingImages(b);
        if(!missing.isEmpty()){
            l.addView(u.gap(10));l.addView(u.text("还需匹配 "+missing.size()+" 张图，按文件名选择原图\n"+String.join("\n",missing.subList(0,Math.min(5,missing.size()))),14,u.amber,false));
        }
        for(String k:new String[]{"cards","quiz"}){
            JSONArray rows=arr(b,k);if(rows.length()==0)continue;
            JSONObject q=rows.optJSONObject(appending?rows.length()-1:0);
            String question=q.optString("stem");l.addView(u.gap(14));
            l.addView(u.text(Planner.label(Planner.kind(q))+"  "+q.optString("ref"),13,u.blue,true));
            l.addView(u.text((question.isEmpty()?"":question+"\n")+q.optString("q"),16,u.ink,false));
            if(!Planner.kind(q).equals("cloze"))l.addView(u.text(q.has("options")?arr(q,"options").optString(q.optInt("answer")):q.optString("a"),15,u.green,false));
        }
        GlassSheet builder=new GlassSheet(a)
            .setTitle("检查题库").setView(a.scroll(l)).setNegativeButton("取消",(d,w)->{preview=null;importNotice="";});
        if(!missing.isEmpty())builder.setNeutralButton("匹配图片",(d,w)->pick(BIND));
        builder.setPositiveButton(missing.isEmpty()?"确认导入":"暂缺图片并导入",(d,w)->install(b));
        builder.setOnCancelListener(d->{preview=null;importNotice="";}).show();
    }
    View banks(){
        Ui u=a.u;LinearLayout l=a.page("我的题库"),s=u.card();
        LinearLayout list=u.col();s.addView(list);
        Map<String,TextView> subViews=new LinkedHashMap<>();
        TreeMap<String,?> keys=new TreeMap<>(a.prefs.getAll());
        for(String key:keys.keySet())if(key.startsWith("course."))courseRow(list,key.substring(7),a.prefs.getString(key,""),false,subViews);
        if(bundledId!=null&&!bundledId.isEmpty()&&(!isBuiltinHidden(a.prefs)||!hasOtherLocalCourse(a.prefs,bundledId))){
            courseRow(list,bundledId,bundledTitle,true,subViews);
        }
        Runnable refreshSubs=()->{
            for(Map.Entry<String,TextView> e:subViews.entrySet()){
                e.getValue().setText(courseSubtitle(e.getKey(),false));
            }
        };
        list.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){
                if(a.syncEngine!=null){
                    a.syncEngine.observeImageProgress(refreshSubs);
                    a.syncEngine.resumePendingImageDownloads();
                }
                refreshSubs.run();
            }
            @Override public void onViewDetachedFromWindow(View v){
                if(a.syncEngine!=null)a.syncEngine.unobserveImageProgress(refreshSubs);
            }
        });
        l.addView(s);
        TextView tip=u.text("长按题库可重命名、同步、导出或删除",12,u.muted,false);
        u.pad(tip,6,8,6,0);
        l.addView(tip);
        if(a.authStore!=null&&a.authStore.isSignedIn()){
            LinearLayout cloudHost=u.col();
            cloudHost.setClipChildren(false);cloudHost.setClipToPadding(false);
            l.addView(cloudHost);
            renderCloudCourses(cloudHost);
            if(a.syncEngine!=null)a.syncEngine.refreshCloudCoursesAsync(()->{
                if(cloudHost.isAttachedToWindow())renderCloudCourses(cloudHost);
            });
        }
        l.addView(u.gap(14));s=u.card();
        s.addView(u.text("添加新课程题库",19,u.ink,true));s.addView(u.gap(7));
        s.addView(u.text("不用懂技术或配 API：把讲义发给豆包 / DeepSeek / Kimi，复制结果回来一键导入。",14,u.muted,false));
        banksClipBanner=u.col();banksClipBanner.setClipChildren(false);banksClipBanner.setClipToPadding(false);
        s.addView(banksClipBanner);
        ai.refreshClipBanner(banksClipBanner);
        s.addView(u.gap(15));
        s.addView(u.clearButton("用免费 AI 制题（推荐 · 3 步搞定）",()->a.open(ai::guidePage)));s.addView(u.gap(10));
        LinearLayout row=u.row();
        u.weight(row,u.button("粘贴 AI 结果",false,this::pasteOrPromptImport));
        row.addView(u.space(10));
        u.weight(row,u.button("导入题库文件",false,()->pick(IMPORT)));
        s.addView(row);
        s.addView(u.gap(10));u.rule(s,0);
        LinearLayout apiRow=u.row();apiRow.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(apiRow,8,11,8,11);
        LinearLayout apiText=u.col();
        apiText.addView(u.text("AI 直接制题（API 自动分批）",15,u.ink,true));
        apiText.addView(u.gap(3));
        apiText.addView(u.text(ai.isConfigured()?"已连接 · "+ai.configuredHost():"适合已有 API Key 的用户",12,ai.isConfigured()?u.green:u.muted,false));
        u.weight(apiRow,apiText);apiRow.addView(u.space(8));
        apiRow.addView(u.icon("right",u.muted,15));
        Liquid.installGhost(u,apiRow,16,0,2,()->a.open(ai::makerPage));
        LinearLayout.LayoutParams apiLp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        apiLp.leftMargin=-u.dp(8);apiLp.rightMargin=-u.dp(8);
        s.addView(apiRow,apiLp);
        l.addView(s);l.addView(u.gap(17));l.addView(u.button("导出当前题库（含图）",false,()->{
            if(a.authStore!=null&&a.authStore.hasPendingImages(a.courseId())){
                a.toast("该题库图片正在后台下载中，完成后即可导出含图文件");
                if(a.syncEngine!=null)a.syncEngine.resumePendingImageDownloads();
                return;
            }
            exportTargetId=null;pick(EXPORT);
        }));l.addView(u.gap(8));
        l.addView(u.button("下载标准 JSON 模板",false,()->pick(TEMPLATE)));return a.pageScroll(l);
    }
    void pasteOrPromptImport(){
        try{
            ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip=cm==null?null:cm.getPrimaryClip();
            CharSequence value=clip==null||clip.getItemCount()==0?null:clip.getItemAt(0).getText();
            if(value!=null&&value.length()>0){
                final String text=value.toString();
                parse(()->text);
                return;
            }
        }catch(Exception ignored){}
        a.toast("未读到剪贴板，请直接粘贴到下方输入框");
        showPasteSheet();
    }
    void showPasteSheet(){
        Ui u=a.u;
        LinearLayout box=u.col();u.pad(box,4,6,4,6);
        EditText input=new EditText(a);
        input.setHint("长按此处粘贴 AI 回复的整段内容（包含 { ... } 即可，前后有多余解释也没关系）");
        input.setTextSize(14);
        input.setTextColor(u.ink);
        input.setHintTextColor(u.muted);
        input.setGravity(Gravity.TOP|Gravity.START);
        input.setMinLines(6);
        input.setMaxLines(10);
        input.setBackground(u.well(16));
        u.pad(input,14,12,14,12);
        box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        new GlassSheet(a).setTitle("粘贴 AI 生成的题库").setView(box)
                .setNegativeButton("取消",null)
                .setPositiveButton("开始检查",(d,w)->{
                    final String text=input.getText().toString();
                    if(text.trim().isEmpty()){a.toast("请先粘贴 AI 返回的题库内容");return;}
                    parse(()->text);
                }).show();
    }
    private static boolean looksLikeWrongFile(String fileName){
        if(fileName==null)return false;
        String lower=fileName.trim().toLowerCase(Locale.ROOT);
        return lower.endsWith(".pdf")||lower.endsWith(".png")||lower.endsWith(".jpg")
                ||lower.endsWith(".jpeg")||lower.endsWith(".webp")||lower.endsWith(".ppt")
                ||lower.endsWith(".pptx")||lower.endsWith(".doc")||lower.endsWith(".docx");
    }
    private void renderCloudCourses(LinearLayout host){
        host.removeAllViews();
        if(a.authStore==null||!a.authStore.isSignedIn())return;
        JSONArray cached=a.authStore.cachedCloudCourses();
        List<JSONObject> remoteOnly=new ArrayList<>();
        for(int i=0;i<cached.length();i++){
            JSONObject item=cached.optJSONObject(i);
            if(item==null)continue;
            String cid=item.optString("courseId","");
            if(cid.isEmpty()||cid.equals(bundledId)||a.prefs.contains("course."+cid))continue;
            remoteOnly.add(item);
        }
        if(remoteOnly.isEmpty())return;
        Ui u=a.u;
        host.addView(u.gap(14));
        LinearLayout card=u.card();
        card.addView(u.text("云端题库",17,u.ink,true));
        card.addView(u.gap(4));
        card.addView(u.text("点击下载到本机（含图片与学习记录），长按可删除云端备份",12.5f,u.muted,false));
        card.addView(u.gap(8));
        LinearLayout list=u.col();
        for(int i=0;i<remoteOnly.size();i++){
            JSONObject item=remoteOnly.get(i);
            if(i>0)u.rule(list,0);
            String cid=item.optString("courseId","");
            String title=item.optString("title",cid);
            int qCnt=item.optInt("questionCount",0);
            int imgCnt=item.optInt("imageCount",0);
            LinearLayout r=u.row();r.setGravity(Gravity.CENTER_VERTICAL);
            u.pad(r,8,12,8,12);
            LinearLayout t=u.col();
            t.addView(u.text(title,16,u.ink,true));
            t.addView(u.gap(4));
            t.addView(u.text(qCnt+" 题  ·  "+imgCnt+" 张图  ·  未下载",13,u.muted,false));
            u.weight(r,t);
            r.addView(u.icon("download",u.blue,18));
            Liquid.installGhost(u,r,16,0,2,()->downloadCloudCourse(cid,title));
            r.setLongClickable(true);
            r.setOnLongClickListener(v->{
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                new GlassSheet(a).setTitle(title)
                        .setItems(new String[]{"下载到本机","从云端删除"},(d,w)->{
                            if(w==0)downloadCloudCourse(cid,title);
                            else confirmDeleteCloudBackup(cid,title,false,()->{if(host.isAttachedToWindow())renderCloudCourses(host);});
                        }).show();
                return true;
            });
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin=-u.dp(8);lp.rightMargin=-u.dp(8);
            list.addView(r,lp);
        }
        card.addView(list);
        host.addView(card);
    }
    private TextView[] showProgressDialog(Dialog[] outDialog,String initialText){
        Ui u=a.u;
        Dialog d=new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel=u.col();panel.setGravity(Gravity.CENTER_HORIZONTAL);
        u.pad(panel,20,22,20,22);
        ProgressBar spinner=new ProgressBar(a);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(u.blue));
        panel.addView(spinner,u.dp(34),u.dp(34));
        panel.addView(u.gap(14));
        TextView label=u.text(initialText,15,u.ink,true);
        label.setGravity(Gravity.CENTER);
        panel.addView(label);
        GlassSheet.present(d,u,panel,false);
        outDialog[0]=d;
        return new TextView[]{label};
    }
    void uploadCourseWithProgress(String id,String title){
        Dialog[] dialogHolder=new Dialog[1];
        TextView[] label=showProgressDialog(dialogHolder,"准备同步「"+title+"」...");
        a.syncEngine.uploadCourseNowAsync(id,step->{
            if(label[0]!=null)label[0].setText(step);
        },res->{
            if(dialogHolder[0]!=null&&dialogHolder[0].isShowing())dialogHolder[0].dismiss();
            a.toast(res.message);
            a.invalidateTabs();
            a.refreshTopPage();
        });
    }
    void downloadCloudCourse(String id,String title){
        Dialog[] dialogHolder=new Dialog[1];
        TextView[] label=showProgressDialog(dialogHolder,"正在下载「"+title+"」...");
        a.syncEngine.downloadCloudCourseAsync(id,step->{
            if(label[0]!=null)label[0].setText(step);
        },res->{
            if(dialogHolder[0]!=null&&dialogHolder[0].isShowing())dialogHolder[0].dismiss();
            a.toast(res.message);
            a.invalidateTabs();
            a.refreshTopPage();
        });
    }
    void confirmDeleteCloudBackup(String id,String title,boolean hasLocal,Runnable onDeleted){
        String msg=hasLocal
                ?"将从云端删除「"+title+"」及不再被引用的云端图片以释放空间。\n本机题库与学习记录完整保留，且不再自动上传此题库（需要时可长按选择「上传到云端」）。"
                :"确定从云端删除「"+title+"」及不再被引用的云端图片吗？删除后其他设备将无法再下载此题库。";
        new GlassSheet(a).setTitle("删除云端备份？")
                .setMessage(msg)
                .setNegativeButton("取消",null)
                .setPositiveButton("确认删除",(d,w)->{
                    Dialog[] dialogHolder=new Dialog[1];
                    showProgressDialog(dialogHolder,"正在删除云端备份...");
                    a.syncEngine.deleteCloudCourseAsync(id,res->{
                        if(dialogHolder[0]!=null&&dialogHolder[0].isShowing())dialogHolder[0].dismiss();
                        a.toast(res.message);
                        a.invalidateTabs();
                        if(onDeleted!=null)onDeleted.run();
                        else a.refreshTopPage();
                    });
                }).show();
    }
    private String courseSubtitle(String id,boolean builtin){
        if(builtin)return "内置示例";
        if(a.syncEngine!=null&&a.syncEngine.isDownloadingImages(id)){
            return "本机题库 · "+a.syncEngine.imageDownloadProgress(id);
        }
        if(a.authStore!=null&&a.authStore.hasPendingImages(id)){
            return "本机题库 · 图片待后台下载";
        }
        if(a.authStore!=null&&a.authStore.isSignedIn()){
            if(a.authStore.isCloudExcluded(id))return "本机题库 · 仅本机（不同步）";
            if(a.authStore.dirtyBanks().contains(id))return "本机题库 · 待同步";
            if(!a.authStore.bankContentHash(id).isEmpty()||a.authStore.hasCloudCourse(id))return "本机题库 · 已同步云端";
            return "本机题库 · 仅本机";
        }
        return "本机题库";
    }
    List<String[]> listLocalBanks(){
        List<String[]> list=new ArrayList<>();
        TreeMap<String,?> keys=new TreeMap<>(a.prefs.getAll());
        for(String key:keys.keySet()){
            if(key.startsWith("course.")){
                String id=key.substring(7);
                String title=a.prefs.getString(key,"");
                if(!id.isEmpty())list.add(new String[]{id,title.isEmpty()?id:title});
            }
        }
        if(bundledId!=null&&!bundledId.isEmpty()&&(!isBuiltinHidden(a.prefs)||list.isEmpty())){
            list.add(new String[]{bundledId,bundledTitle==null||bundledTitle.isEmpty()?bundledId:bundledTitle});
        }
        return list;
    }
    void courseRow(LinearLayout list,String id,String title,boolean builtin){
        courseRow(list,id,title,builtin,null);
    }
    void courseRow(LinearLayout list,String id,String title,boolean builtin,Map<String,TextView> subViews){
        Ui u=a.u;if(list.getChildCount()>0)u.rule(list,0);
        LinearLayout r=u.row();r.setGravity(Gravity.CENTER_VERTICAL);
        u.pad(r,8,12,8,12);
        boolean active=id.equals(a.courseId());LinearLayout t=u.col();
        t.addView(u.text(title,17,u.ink,true));t.addView(u.gap(5));
        TextView subView=u.text(courseSubtitle(id,builtin),13,u.muted,false);
        if(!builtin&&subViews!=null)subViews.put(id,subView);
        t.addView(subView);
        u.weight(r,t);
        if(active){
            TextView badge=u.text("使用中",12,u.blue,true);
            Liquid.installBadge(u,badge,u.blue,12);
            u.pad(badge,9,4,9,4);
            r.addView(badge);
            r.addView(u.space(8));
        }
        r.addView(u.icon(active?"check":"right",active?u.blue:u.muted,18));
        Liquid.installGhost(u,r,16,0,2,()->{if(!active)load(id);});
        r.setLongClickable(true);
        r.setOnLongClickListener(v->{
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            showCourseMenu(id,title,builtin);
            return true;
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin=-u.dp(8);lp.rightMargin=-u.dp(8);
        list.addView(r,lp);
    }
    void showCourseMenu(String id,String title,boolean builtin){
        boolean active=id.equals(a.courseId());
        List<String> labels=new ArrayList<>();
        List<Runnable> actions=new ArrayList<>();
        if(!active){labels.add("切换至此题库");actions.add(()->load(id));}
        if(!builtin&&a.authStore!=null&&a.authStore.isSignedIn()){
            boolean inCloud=!a.authStore.bankContentHash(id).isEmpty()||a.authStore.hasCloudCourse(id);
            boolean excluded=a.authStore.isCloudExcluded(id);
            labels.add((excluded||!inCloud)?"上传到云端":"立即同步到云端");
            actions.add(()->uploadCourseWithProgress(id,title));
            if(inCloud){
                labels.add("仅删除云端备份");
                actions.add(()->confirmDeleteCloudBackup(id,title,true,null));
            }
        }
        if(!builtin){labels.add("重命名");actions.add(()->promptRename(id,title));}
        labels.add("导出题库（含图）");actions.add(()->{
            if(!builtin&&a.authStore!=null&&a.authStore.hasPendingImages(id)){
                a.toast("该题库图片正在后台下载中，完成后即可导出含图文件");
                if(a.syncEngine!=null)a.syncEngine.resumePendingImageDownloads();
                return;
            }
            exportTargetId=id;pick(EXPORT);
        });
        labels.add("删除题库");actions.add(()->confirmDelete(id,title));
        new GlassSheet(a).setTitle(title)
                .setItems(labels.toArray(new String[0]),(d,w)->actions.get(w).run())
                .show();
    }
    void promptRename(String id,String currentTitle){
        if(!isValidCourseId(id)||id.equals(bundledId))return;
        Ui u=a.u;
        LinearLayout box=u.col();u.pad(box,4,6,4,6);
        EditText input=new EditText(a);
        input.setText(currentTitle);
        input.setSelection(currentTitle.length());
        input.setSingleLine(true);
        input.setTextSize(16);
        input.setTextColor(u.ink);
        input.setHint("输入新的题库名称");
        input.setHintTextColor(u.muted);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        input.setBackground(u.well(14));
        u.pad(input,14,12,14,12);
        box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        new GlassSheet(a).setTitle("重命名题库").setView(box)
                .setNegativeButton("取消",null)
                .setPositiveButton("保存",(d,w)->{
                    String next=input.getText().toString().trim();
                    if(next.isEmpty()){a.toast("名称不能为空");return;}
                    if(next.equals(currentTitle))return;
                    renameCourse(id,next);
                })
                .show();
    }
    void renameCourse(String id,String newTitle){
        work(()->renameLocalBank(a,id,bundledId,newTitle),ok->{
            if(!ok){a.toast("重命名未完成");return;}
            if(a.authStore!=null)a.authStore.markBankDirty(id);
            if(id.equals(a.courseId())&&a.bank!=null){
                set(a.bank,"title",newTitle);
                a.invalidateTabs();
            }
            a.refreshTopPage();
            a.toast("已重命名为「"+newTitle+"」");
            if(a.syncEngine!=null)a.syncEngine.scheduleAutoSync(false);
        });
    }
    void confirmDelete(String id,String title){
        if(id==null||id.isEmpty())return;
        boolean builtin=id.equals(bundledId);
        if(builtin&&!hasOtherLocalCourse(a.prefs,bundledId)){
            a.toast("至少保留一套题库，请先导入新题库后再删除");
            return;
        }
        Ui u=a.u;
        boolean active=id.equals(a.courseId());
        boolean hasCloud=!builtin&&a.authStore!=null&&a.authStore.isSignedIn()
                &&(!a.authStore.bankContentHash(id).isEmpty()||a.authStore.hasCloudCourse(id));
        LinearLayout box=u.col();u.pad(box,4,4,4,8);
        String msg=(builtin
                ?"确定删除内置题库「"+title+"」吗？删除后将不再显示在题库列表中（删空全部自定义题库时会自动恢复）。"
                :"确定删除「"+title+"」吗？删除后需重新导入题库文件才能使用。")
                +(active?"\n当前正在使用该题库，删除后将自动切换至其他可用题库。":"");
        box.addView(u.text(msg,15,u.muted,false));
        box.addView(u.gap(14));
        Switch clearBox=GlassSheet.preference(u,"同时清除本机学习记录、收藏与计划",true);
        clearBox.setTextSize(14);
        box.addView(clearBox);
        Switch cloudBox=null;
        if(hasCloud){
            box.addView(u.gap(4));
            cloudBox=GlassSheet.preference(u,"同时删除云端题库备份",false);
            cloudBox.setTextSize(14);
            box.addView(cloudBox);
        }
        final Switch finalCloudBox=cloudBox;
        new GlassSheet(a).setTitle("删除题库").setView(box)
                .setNegativeButton("取消",null)
                .setPositiveButton("确认删除",(d,w)->deleteCourse(id,title,clearBox.isChecked(),finalCloudBox!=null&&finalCloudBox.isChecked()))
                .show();
    }
    void deleteCourse(String id,String title,boolean clearProgress){
        deleteCourse(id,title,clearProgress,false);
    }
    void deleteCourse(String id,String title,boolean clearProgress,boolean deleteCloud){
        if(!isValidCourseId(id))return;
        boolean builtin=id.equals(bundledId);
        if(builtin&&!hasOtherLocalCourse(a.prefs,bundledId)){a.toast("至少保留一套题库，请先导入新题库后再删除");return;}
        if(!builtin&&a.syncEngine!=null)a.syncEngine.cancelImageDownload(id);
        final boolean wasActive=id.equals(a.courseId());
        work(()->deleteLocalBank(a,id,bundledId,clearProgress),ok->{
            if(!ok){
                if(builtin)a.toast("至少保留一套题库，请先导入新题库后再删除");
                return;
            }
            if(a.authStore!=null)a.authStore.clearCourseLocalSync(id,clearProgress);
            a.toast("已删除「"+title+"」");
            if(!builtin&&deleteCloud&&a.syncEngine!=null){
                a.syncEngine.deleteCloudCourseAsync(id,res->{
                    a.toast(res.message);
                    a.invalidateTabs();
                    a.refreshTopPage();
                });
            }
            a.invalidateTabs();
            if(wasActive){
                String next=pickFallbackCourse(a.prefs,bundledId,id);
                load(next);
            }else{
                a.refreshTopPage();
            }
        });
    }
    View backups(){
        Ui u=a.u;LinearLayout l=a.page("记录与备份"),card=u.card();
        card.addView(u.text("学习记录",19,u.ink,true));card.addView(u.gap(8));
        card.addView(u.text(a.bank.optString("title")+"  ·  已练 "+a.records().length()+" 题",15,u.blue,false));card.addView(u.gap(11));
        card.addView(u.text("记录保存在本机，包含进度、计划、收藏和回顾日历。旧版用户可先在原应用导出记录，再在这里导入。同一门课只需迁移一次。",15,u.muted,false));card.addView(u.gap(18));
        LinearLayout row=u.row();u.weight(row,u.clearButton("导出记录",()->pick(PROGRESS)));row.addView(u.space(10));u.weight(row,u.button("导入记录",false,()->pick(RECORDS)));
        card.addView(row);l.addView(card);l.addView(u.gap(18));l.addView(u.text("知返·原生   "+Updater.currentVersionName(a)+"   ·   离线使用",14,u.muted,false));return a.pageScroll(l);
    }
    View feedbackOptions(){
        AnswerFeedback.Style[] styles=AnswerFeedback.Style.values();
        String[] titles=new String[styles.length];
        AnswerFeedback.Style current=a.feedback.choice();
        int initial=0;
        for(int i=0;i<styles.length;i++){
            titles[i]=styles[i].title;
            if(styles[i]==current)initial=i;
        }
        return segmentedOptions(titles,initial,idx->{
            a.prefs.edit().putString(AnswerFeedback.KEY,styles[idx].name()).apply();
            a.feedback.play(null);
        });
    }
    View segmentedOptions(String[] titles,int initialIndex,java.util.function.IntConsumer onSelect){
        return new SegmentedGlass(a.u,titles,initialIndex,onSelect);
    }
    /** Translucent segmented control with a spring-driven Liquid Glass thumb matching ButtonLens press physics. */
    private final class SegmentedGlass extends FrameLayout {
        private final Ui u;
        private final int count;
        private final View thumb;
        private final Liquid thumbLiquid;
        private final TextView[] labels;
        private final Spring posSpring=new Spring();
        private final Spring pressure=new Spring();
        private final int slop;
        private final android.view.Choreographer.FrameCallback frame=this::step;
        private ButtonLens.Light lighting;
        private boolean scheduled,held,dragging;
        private int pointer=-1;
        private float downX,fingerX,fingerY,pullX,pullY,releasePhase=1f,releaseLight;
        private boolean sweepRight;
        private long lastFrame;
        private int selectedIndex;
        private int slotWidth;
        SegmentedGlass(Ui u,String[] titles,int initialIndex,java.util.function.IntConsumer onSelect){
            super(a);
            this.u=u;
            this.count=titles.length;
            this.selectedIndex=Math.max(0,Math.min(titles.length-1,initialIndex));
            slop=ViewConfiguration.get(a).getScaledTouchSlop();
            setBackground(u.well(27));
            u.pad(this,4,4,4,4);
            setClipChildren(false);
            setClipToPadding(false);

            thumb=new View(a);
            if(u.glass){
                thumbLiquid=new Liquid(u,u.surface,Liquid.CLEAR);
                thumb.setBackground(thumbLiquid);
                GlassLight.attachSheen(u,thumb,u.blue,0f);
                u.floatView(thumb,u.dark?2.5f:3.5f);
            }else{
                thumbLiquid=null;
                thumb.setBackground(u.round(u.surface,23));
            }
            addView(thumb,new LayoutParams(0,u.dp(48),Gravity.START|Gravity.CENTER_VERTICAL));

            LinearLayout row=u.row();
            labels=new TextView[titles.length];
            for(int i=0;i<titles.length;i++){
                final int idx=i;
                TextView option=u.text(titles[i],16,u.muted,true);
                option.setGravity(Gravity.CENTER);
                option.setMinHeight(u.dp(48));
                option.setFocusable(true);
                option.setOnClickListener(v->{
                    select(idx,true);
                    if(onSelect!=null)onSelect.accept(idx);
                });
                labels[i]=option;
                u.weight(row,option);
            }
            addView(row,new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,u.dp(48)));
            row.setTranslationZ(u.dp(5f));
            select(selectedIndex,false);
        }
        private boolean animated(){return u.glass&&android.animation.ValueAnimator.areAnimatorsEnabled();}
        private void select(int idx,boolean animate){
            boolean changed=idx!=selectedIndex;
            if(changed)sweepRight=idx>selectedIndex;
            selectedIndex=idx;
            for(int i=0;i<labels.length;i++){
                boolean active=i==idx;
                labels[i].setSelected(active);
                labels[i].setTextColor(active?u.blue:u.muted);
            }
            if(slotWidth<=0)return;
            float target=idx*slotWidth;
            if(!animate||!animated()||!isAttachedToWindow()){
                stopSpring();
                posSpring.snap(target);
                pressure.snap(0);
                releasePhase=1f;pullX=pullY=0f;lighting=null;
                thumb.setTranslationX(target);
                applyLens(0f,0f);
                return;
            }
            if(changed){
                releasePhase=0f;
                releaseLight=.9f;
                if(lighting==null)lighting=new ButtonLens.Light();
                ensureTick();
            }
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pointer=e.getPointerId(0);
                downX=fingerX=e.getX();
                fingerY=e.getY();
                pullX=pullY=0f;
                dragging=false;
                held=true;
                if(animated()){
                    lighting=new ButtonLens.Light();
                    releasePhase=1f;
                    applyLens(.34f,0f);
                    ensureTick();
                }
            }else if(pointer>=0){
                int idx=e.findPointerIndex(pointer);
                boolean lost=idx<0||action==MotionEvent.ACTION_CANCEL
                        ||(action==MotionEvent.ACTION_POINTER_UP&&idx==e.getActionIndex());
                if(!lost&&action==MotionEvent.ACTION_MOVE){
                    fingerX=e.getX(idx);
                    fingerY=e.getY(idx);
                    if(!dragging&&Math.abs(fingerX-downX)>slop)dragging=true;
                    if(animated()){
                        pullX=4f*u.density*(float)Math.tanh((fingerX-downX)/(24f*u.density));
                        pullY=1.6f*u.density*(float)Math.tanh((fingerY-u.dp(28))/(16f*u.density));
                        applyLens(Math.max(.34f,Liquid.clamp((float)pressure.x)),0f);
                        ensureTick();
                    }
                }
                if(lost||action==MotionEvent.ACTION_UP){
                    boolean wasDragging=dragging;
                    held=false;
                    dragging=false;
                    pointer=-1;
                    if(!lost&&wasDragging&&slotWidth>0){
                        float local=fingerX-getPaddingLeft();
                        int dest=Math.max(0,Math.min(count-1,(int)(local/slotWidth)));
                        if(dest!=selectedIndex){
                            sweepRight=dest>selectedIndex;
                            labels[dest].performClick();
                        }
                    }
                    if(animated()){
                        releasePhase=0f;
                        releaseLight=Math.max(.4f,Liquid.clamp((float)pressure.x));
                        pressure.v+=4.2*(1-Liquid.clamp((float)pressure.x));
                        ensureTick();
                    }else{
                        pullX=pullY=0f;
                        applyLens(0f,0f);
                    }
                    if(wasDragging){
                        MotionEvent cancel=MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
            }
            return super.dispatchTouchEvent(e);
        }
        private void ensureTick(){
            if(!scheduled&&isAttachedToWindow()){
                scheduled=true;
                lastFrame=0;
                android.view.Choreographer.getInstance().postFrameCallback(frame);
            }
        }
        private void applyLens(float glow,float sweep){
            if(thumbLiquid==null)return;
            float hx=fingerX-getPaddingLeft()-thumb.getTranslationX();
            float hy=fingerY-getPaddingTop();
            thumbLiquid.setHotspot(hx,hy);
            thumbLiquid.motion(pullX,pullY,sweep,sweepRight,Liquid.clamp((float)pressure.x),lighting);
            thumbLiquid.setLevel(Math.round(Liquid.clamp(glow)*10000));
        }
        private void step(long now){
            scheduled=false;
            if(!isAttachedToWindow()||!animated()){
                stopSpring();
                float target=selectedIndex*slotWidth;
                posSpring.snap(target);
                pressure.snap(0);
                releasePhase=1f;pullX=pullY=0f;lighting=null;
                thumb.setTranslationX(target);
                applyLens(0f,0f);
                return;
            }
            double dt=lastFrame==0?1.0/60:Math.min(1.0/30,Math.max(0,(now-lastFrame)*1e-9));
            lastFrame=now;
            double target=dragging&&slotWidth>0
                    ?Math.max(0,Math.min((count-1)*slotWidth,fingerX-getPaddingLeft()-slotWidth*.5f))
                    :selectedIndex*slotWidth;
            boolean moving=posSpring.step(target,dragging?34:24,dragging?.84:.70,dt);
            boolean pressing=pressure.step(held?1:0,held?28:23,held?.72:.58,dt);
            boolean lit=held&&lighting!=null&&lighting.advance((float)dt);
            thumb.setTranslationX((float)posSpring.x);
            float force=Liquid.clamp((float)pressure.x);
            float glow;
            float sweep=0f;
            if(held){
                glow=.34f+.66f*force;
            }else{
                if(releasePhase<1f)releasePhase=Math.min(1f,releasePhase+(float)dt/.28f);
                sweep=releasePhase;
                float flash=1f-Liquid.smooth(sweep);
                glow=Math.max(force,releaseLight*flash);
                float tail=(float)(Math.cos(sweep*12.0)*Math.exp(-sweep*4.2));
                pullX*=tail;pullY*=tail;
                if(sweep>=1f){pullX=pullY=0f;lighting=null;}
            }
            applyLens(glow,sweep);
            if(held||moving||pressing||lit||releasePhase<1f){
                scheduled=true;
                android.view.Choreographer.getInstance().postFrameCallback(frame);
            }else{
                posSpring.snap(target);
                pressure.snap(0);
                thumb.setTranslationX((float)target);
                pullX=pullY=0f;lighting=null;
                applyLens(0f,0f);
                lastFrame=0;
            }
        }
        private void stopSpring(){
            if(scheduled){
                android.view.Choreographer.getInstance().removeFrameCallback(frame);
                scheduled=false;
            }
            lastFrame=0;
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            int inner=Math.max(0,r-l-getPaddingLeft()-getPaddingRight());
            int w=count==0?0:inner/count;
            if(w!=slotWidth&&w>0){
                slotWidth=w;
                LayoutParams lp=(LayoutParams)thumb.getLayoutParams();
                lp.width=w;
                thumb.setLayoutParams(lp);
                stopSpring();
                float target=selectedIndex*w;
                posSpring.snap(target);
                thumb.setTranslationX(target);
            }
        }
        @Override protected void onDetachedFromWindow(){
            stopSpring();
            GlassLight.detachSheen(thumb);
            super.onDetachedFromWindow();
        }
    }
    void pick(int code){
        boolean create=code>=EXPORT;
        Intent i=new Intent(create?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        i.setType(create?"application/json":code==BIND?"image/*":"*/*");i.addCategory(Intent.CATEGORY_OPENABLE);
        String cid=(code==EXPORT&&exportTargetId!=null)?exportTargetId:a.courseId();
        if(create)i.putExtra(Intent.EXTRA_TITLE,code==TEMPLATE?"题库模板.json":(code==EXPORT?"知返-题库-":"知返-记录-")+cid+"-"+a.today()+".json");
        if(code==BIND)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{a.startActivityForResult(i,code);}catch(ActivityNotFoundException e){a.toast("未找到系统文件选择器");}
    }
    String name(Uri uri)throws Exception{
        try(Cursor c=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())return c.getString(0);
        }
        throw new IOException("无法读取图片文件名");
    }
    byte[] input(Uri uri,int limit)throws Exception{
        if(!"content".equals(uri.getScheme()))throw new IOException("请使用系统文件选择器");
        return read(a.getContentResolver().openInputStream(uri),limit);
    }
    void result(int code,int result,Intent data){
        if(code==AI_TEXT||code==AI_IMAGES||code==AI_PDF||code==AI_EXPORT_PDF){ai.onActivityResult(code,result,data);return;}
        if(result!=Activity.RESULT_OK||data==null){if(code==BIND)showImport();if(code==EXPORT)exportTargetId=null;return;}
        if(a.state==null){if(code==EXPORT)exportTargetId=null;a.toast("请重新选择文件");return;}
        Uri uri=data.getData();
        if(code==BIND){
            if(preview==null){a.toast("请重新导入题库再匹配图片");return;}
            JSONObject b=preview;
            work(()->{
                List<Uri> uris=new ArrayList<>();ClipData clip=data.getClipData();
                if(clip!=null){for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());}
                else if(uri!=null)uris.add(uri);
                Map<String,String> urls=new LinkedHashMap<>();long bytes=0;
                for(Uri f:uris){
                    byte[] raw=input(f,8);bytes+=raw.length;if(bytes>36*MB)throw new IOException("图片过多，请分批选择");
                    android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();opt.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(raw,0,raw.length,opt);
                    if(opt.outWidth<=0||opt.outHeight<=0)throw new IOException("无法识别图片");
                    String label=name(f);if(urls.containsKey(label))throw new IOException("同名图片请只选择一份");
                    urls.put(label,"data:"+opt.outMimeType+";base64,"+Base64.getEncoder().encodeToString(raw));
                }
                int bound=BankIO.bindImages(b,urls);
                BankIO.checkSize(b,splitImageEncodedBytes(a,b));
                return bound;
            },n->{a.toast("已匹配 "+n+" 张图");showImport();});
        }else if(uri!=null&&code==IMPORT){
            String pickedName="";
            try{pickedName=name(uri);}catch(Exception ignored){}
            if(looksLikeWrongFile(pickedName)){
                new GlassSheet(a).setTitle("这不是题库文件")
                        .setMessage("「导入题库文件」只接收已经整理好的 .json 或 .tsv 题库。\n\n如果你选的是 PPT、PDF 或课堂照片，请点下方去「用免费 AI 制题」转换成题库后再导入。")
                        .setNegativeButton("知道了",null)
                        .setPositiveButton("去用免费 AI 制题",(d,w)->a.open(ai::guidePage))
                        .show();
                return;
            }
            parse(()->new String(input(uri,48),UTF_8));
        }
        else if(uri!=null&&code==RECORDS){
            work(()->Backup.parse(new String(input(uri,5),UTF_8),a.bank,a.lookup.keySet()),b->
                new GlassSheet(a).setTitle("导入 "+obj(b,"records").length()+" 道题的记录？")
                .setMessage("这会替换本课程的进度、学习计划和收藏。其他课程不受影响。")
                .setNegativeButton("取消",null).setPositiveButton("确认导入",(d,w)->a.restore(b)).show());
        }else if(uri!=null&&(code==EXPORT||code==TEMPLATE||code==PROGRESS)){
            final String target=code==EXPORT?exportTargetId:null;
            if(code==EXPORT)exportTargetId=null;
            final byte[] progressBytes=code==PROGRESS?Backup.export(a.state).toString().getBytes(UTF_8):null;
            work(()->{
                if(!"content".equals(uri.getScheme()))throw new IOException("请使用系统文件选择器");
                try(OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("文件无法写入");
                    if(code==TEMPLATE){
                        out.write(asset("template.json").getBytes(UTF_8));
                    }else if(code==PROGRESS){
                        out.write(progressBytes);
                    }else{
                        JSONObject tb;
                        if(target==null||target.equals(a.courseId()))tb=a.bank;
                        else if(target.equals(bundledId))tb=new JSONObject(asset("course.json"));
                        else{
                            tb=existing(target);
                            if(tb==null)throw new IOException("这份题库没有保存在本机。");
                        }
                        images.writeExportBank(tb,out);
                    }
                }
                return "导出完成";
            },a::toast);
        }
    }
}
