package com.classicfoo.email;

import android.app.*;
import android.animation.ValueAnimator;
import android.accounts.Account;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.webkit.*;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import org.json.*;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static final int BG=0xfffafafa,FG=0xff202020,MUTED=0xff777777,LINE=0xffe1e1e1;
    static final String SCOPE="https://www.googleapis.com/auth/gmail.modify";
    static final int AUTH=19,SAVE=20;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    final ExecutorService listIo=Executors.newSingleThreadExecutor(),reader=Executors.newFixedThreadPool(2);
    Future<?> listTask,openTask;
    final List<JSONObject> rows=new ArrayList<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    LinearLayout root,head,threadTools; TextView status,empty; ListView inboxList; RowsAdapter adapter; EditText search;
    View threadBody; WebView mailWeb; MailDocument activeDocument; ImageButton threadMore; ProgressBar inboxProgress,readerProgress;
    volatile GmailApi api; InboxSnapshot snapshot; String email="",label="INBOX",query="",next="",opened="",resumeThread="";
    boolean loading,listLoading,pageKnown,authenticating,composeOpen; volatile boolean destroyed; int epoch,listEpoch,scrollIndex,scrollOffset;
    JSONObject selected; String saveMsg; JSONObject savePart;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(String v,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(v);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    LinearLayout col(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    LinearLayout row(){LinearLayout c=new LinearLayout(this);c.setGravity(Gravity.CENTER_VERTICAL);return c;}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    void line(LinearLayout p){View v=new View(this);v.setBackgroundColor(LINE);p.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    Button button(String label,Runnable run){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextColor(FG);b.setOnClickListener(v->run.run());return b;}
    ImageButton icon(int res,String desc,Runnable run){ImageButton b=new ImageButton(this);b.setImageResource(res);b.setImageTintList(ColorStateList.valueOf(FG));b.setBackgroundColor(Color.TRANSPARENT);b.setContentDescription(desc);b.setTooltipText(desc);b.setOnClickListener(v->run.run());return b;}
    void addIcon(LinearLayout p,int res,String desc,Runnable r){p.addView(icon(res,desc,r),new LinearLayout.LayoutParams(dp(48),dp(48)));}
    void weighted(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void base(){disposeMailWeb();threadBody=null;threadTools=null;threadMore=null;inboxProgress=null;readerProgress=null;root=col();root.setBackgroundColor(BG);if(Build.VERSION.SDK_INT>=35){root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(s.left,s.top,s.right,s.bottom);return i;});}setContentView(root);root.requestApplyInsets();}
    void disposeMailWeb(){if(activeDocument!=null){activeDocument.closed=true;activeDocument=null;}if(mailWeb!=null){WebView old=mailWeb;mailWeb=null;try{old.stopLoading();}catch(Exception ignored){}if(old.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)old.getParent()).removeView(old);old.destroy();}}
    void animateIn(View view,int offset){
        if(view==null||!ValueAnimator.areAnimatorsEnabled())return;
        view.setAlpha(0.72f);view.setTranslationX(dp(offset));
        view.animate().alpha(1f).translationX(0f).setDuration(150).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    ProgressBar thinProgress(){ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setIndeterminate(true);p.setIndeterminateTintList(ColorStateList.valueOf(MUTED));return p;}
    void banner(String value){if(status!=null)status.setText(value);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String saved(){return getPreferences(MODE_PRIVATE).getString("account","");}
    @Override public void onCreate(Bundle b){super.onCreate(b);snapshot=new InboxSnapshot(this);connectScreen("");if(!saved().isEmpty())authorize();}
    void connectScreen(String error){
        base();LinearLayout c=col();c.setGravity(Gravity.CENTER);pad(c,28,24);root.addView(c,new LinearLayout.LayoutParams(-1,-1));
        TextView title=text("Mail",34,FG,true);c.addView(title);
        TextView sub=text("A simple personal Gmail client",16,MUTED,false);pad(sub,0,10);c.addView(sub);
        TextView note=text("Sign in with your Google account. Your email is fetched directly from Gmail; this app has no external server.",15,MUTED,false);note.setGravity(Gravity.CENTER);pad(note,0,12);c.addView(note);
        status=text(error,14,MUTED,false);status.setGravity(Gravity.CENTER);c.addView(status);
        c.addView(button("Connect Gmail",this::authorize));if(!saved().isEmpty())c.addView(button("Choose another account",()->{snapshot.clear();resumeThread="";getPreferences(MODE_PRIVATE).edit().remove("account").apply();authorize();}));
        c.addView(button("Setup information",()->new AlertDialog.Builder(this).setTitle("Google authorization").setMessage("Mail requires an Android OAuth client registered for com.classicfoo.email, the installed signing certificate and the Gmail API enabled. Only use your own Google account. No password is stored.").setPositiveButton("OK",null).show()));
    }
    void authorize(){
        if(authenticating||destroyed)return;authenticating=true;banner("Connecting to Google…");
        AuthorizationRequest.Builder b=AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(SCOPE)));
        String account=saved();if(!account.isEmpty())b.setAccount(new Account(account,"com.google"));
        Identity.getAuthorizationClient(this).authorize(b.build()).addOnSuccessListener(this,r->{
            if(r.hasResolution()){try{startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}catch(Exception e){authenticating=false;banner("Couldn't open Google authorization.");}}
            else authorized(r);
        }).addOnFailureListener(this,e->{authenticating=false;banner("Google authorization unavailable. Check the account and app registration.");});
    }
    void authorized(AuthorizationResult result){
        authenticating=false;String token=result.getAccessToken();
        if(token==null||token.isEmpty()||!result.getGrantedScopes().contains(SCOPE)){banner("Gmail permission was not granted.");return;}
        final GmailApi client=new GmailApi(token);final String expected=saved();
        if(!expected.isEmpty())client.session.setRenew(new GoogleTokenRenewal(this,expected,SCOPE));
        authenticating=true;banner("Checking Gmail account…");
        io.execute(()->{try{
            String addr=client.profile();
            if(!expected.isEmpty()&&!expected.equalsIgnoreCase(addr))throw new IOException("Account changed");
            client.session.setRenew(new GoogleTokenRenewal(this,addr,SCOPE));
            List<JSONObject> cached=snapshot.load(addr);client.seedMetadata(cached);
            runOnUiThread(()->{if(destroyed)return;authenticating=false;api=client;email=addr;getPreferences(MODE_PRIVATE).edit().putString("account",addr).apply();
                rows.clear();next="";pageKnown=false;scrollIndex=scrollOffset=0;opened="";selected=null;
                label="INBOX";query="";rows.addAll(cached);showInbox();load(false);
                String resume=resumeThread;resumeThread="";if(!resume.isEmpty())open(resume);
            });
        }catch(Exception e){runOnUiThread(()->{if(!destroyed){authenticating=false;banner(problem(e));}});}});

    }
    String problem(Exception e){if(e instanceof GmailApi.ApiError){int c=((GmailApi.ApiError)e).code;if(c==401)return "Google needs you to reconnect Gmail.";if(c==403)return "Gmail access denied. Check Google permission and API setup.";if(c==429)return "Too many requests. Try again shortly.";return "Gmail request failed ("+c+"). Try again.";}return "Couldn't reach Gmail. Check your connection and try again.";}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
        if(req==AUTH){authenticating=false;if(result!=RESULT_OK||data==null){banner("Sign-in cancelled.");return;}try{authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}catch(Exception e){banner("Google could not authorize Gmail.");}}
        if(req==SAVE&&result==RESULT_OK&&data!=null&&data.getData()!=null&&savePart!=null){Uri out=data.getData();JSONObject part=savePart;String msg=saveMsg;GmailApi c=api;savePart=null;saveMsg=null;if(c==null)return;io.execute(()->{try{byte[] bytes=c.attachment(msg,part);try(OutputStream os=getContentResolver().openOutputStream(out,"w")){if(os==null)throw new IOException();os.write(bytes);}runOnUiThread(()->toast("Attachment saved"));}catch(Exception e){runOnUiThread(()->toast("Couldn't save attachment."));}});}
    }
    String folder(){switch(label){case "INBOX":return "Inbox";case "SENT":return "Sent";case "STARRED":return "Starred";case "TRASH":return "Trash";default:return "All mail";}}
    void showInbox(){
        opened="";selected=null;base();
        head=row();pad(head,8,2);addIcon(head,R.drawable.ic_more,"Folders and account",this::folders);
        LinearLayout labels=col();labels.addView(text(folder(),25,FG,true));labels.addView(text(email,12,MUTED,false));weighted(head,labels);
        addIcon(head,R.drawable.ic_compose,"Compose",()->compose(null));root.addView(head);
        LinearLayout sr=row();pad(sr,12,3);search=new EditText(this);search.setSingleLine(true);search.setTextSize(16);search.setHint("Search mail");search.setText(query);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);weighted(sr,search);
        search.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_SEARCH){doSearch();return true;}return false;});
        addIcon(sr,R.drawable.ic_search,"Search",this::doSearch);root.addView(sr);
        LinearLayout controls=row();pad(controls,12,0);status=text("",12,MUTED,false);weighted(controls,status);controls.addView(button("Refresh",()->load(false)));root.addView(controls);inboxProgress=thinProgress();root.addView(inboxProgress,new LinearLayout.LayoutParams(-1,dp(3)));inboxProgress.setVisibility(listLoading?View.VISIBLE:View.GONE);line(root);
        FrameLayout container=new FrameLayout(this);inboxList=new ListView(this);
        inboxList.setDivider(new android.graphics.drawable.ColorDrawable(LINE));inboxList.setDividerHeight(dp(1));inboxList.setCacheColorHint(Color.TRANSPARENT);
        empty=text("",15,MUTED,false);pad(empty,18,18);container.addView(inboxList,new FrameLayout.LayoutParams(-1,-1));container.addView(empty,new FrameLayout.LayoutParams(-1,-1));inboxList.setEmptyView(empty);
        root.addView(container,new LinearLayout.LayoutParams(-1,0,1));adapter=new RowsAdapter();inboxList.setAdapter(adapter);
        inboxList.setOnItemClickListener((parent,view,position,id)->{if(position>=rows.size()){load(true);return;}rememberPosition();open(rows.get(position).optString("id"));});
        renderRows();ListView current=inboxList;current.post(()->{if(current==inboxList&&opened.isEmpty()&&!rows.isEmpty())current.setSelectionFromTop(Math.min(scrollIndex,rows.size()-1),scrollOffset);});
        banner(listLoading?"Refreshing…":rows.size()+" loaded");
    }
    void resetList(){
        listEpoch++;if(listTask!=null)listTask.cancel(true);listLoading=false;pageKnown=false;rows.clear();next="";scrollIndex=scrollOffset=0;
    }
    void rememberPosition(){if(inboxList!=null){scrollIndex=inboxList.getFirstVisiblePosition();View first=inboxList.getChildAt(0);scrollOffset=first==null?0:first.getTop();}}
    void doSearch(){query=search.getText().toString().trim();label="";((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);resetList();showInbox();load(false);}
    void folders(){
        String[] names={"Inbox","Starred","Sent","All mail","Trash","Reconnect Gmail","Disconnect and clear local session"};
        String[] ids={"INBOX","STARRED","SENT","","TRASH"};
        new AlertDialog.Builder(this).setTitle("Mail").setItems(names,(d,i)->{if(i<ids.length){if(label.equals(ids[i])&&query.isEmpty())return;label=ids[i];query="";resetList();showInbox();load(false);}else if(i==5){reconnect();}else{new AlertDialog.Builder(this).setMessage("Disconnect Mail? Your Gmail messages will remain in Google.").setPositiveButton("Disconnect",(x,y)->{epoch++;api=null;resetList();selected=null;email="";loading=false;snapshot.clear();resumeThread="";getPreferences(MODE_PRIVATE).edit().clear().apply();connectScreen("");}).setNegativeButton("Cancel",null).show();}}).show();
    }
    void reconnect(){
        if(authenticating||destroyed)return;
        resumeThread=opened;api=null;resetList();epoch++;if(openTask!=null)openTask.cancel(true);loading=false;connectScreen("");authorize();
    }
    final class Cell {
        final LinearLayout view;final TextView sender,stamp,subject,snippet;
        Cell(){view=col();pad(view,16,11);
            LinearLayout top=row();sender=text("",15,FG,false);sender.setMaxLines(1);sender.setEllipsize(TextUtils.TruncateAt.END);weighted(top,sender);
            stamp=text("",12,MUTED,false);top.addView(stamp);view.addView(top);
            subject=text("",15,FG,false);subject.setMaxLines(1);subject.setEllipsize(TextUtils.TruncateAt.END);view.addView(subject);
            snippet=text("",13,MUTED,false);snippet.setMaxLines(2);snippet.setEllipsize(TextUtils.TruncateAt.END);view.addView(snippet);view.setTag(this);
        }
        void bind(JSONObject t){JSONObject m=GmailApi.last(t);boolean unread=GmailApi.label(t,"UNREAD");
            String from=GmailApi.head(m,label.equals("SENT")?"To":"From");int lt=from.indexOf('<');if(lt>0)from=from.substring(0,lt).trim();
            if(from.length()>1&&from.charAt(0)=='"'&&from.charAt(from.length()-1)=='"')from=from.substring(1,from.length()-1);
            sender.setText(from.isEmpty()?"Unknown sender":from);sender.setTypeface(Typeface.DEFAULT,unread?Typeface.BOLD:Typeface.NORMAL);
            long millis=m.optLong("internalDate",0);String date="";if(millis>0){LocalDateTime local=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime();date=local.toLocalDate().equals(LocalDate.now())?local.format(DateTimeFormatter.ofPattern("h:mm a")):local.format(DateTimeFormatter.ofPattern("d MMM"));}stamp.setText(date);
            String sub=GmailApi.head(m,"Subject");subject.setText((GmailApi.label(t,"STARRED")?"★  ":"")+(sub.isEmpty()?"(No subject)":sub));subject.setTypeface(Typeface.DEFAULT,unread?Typeface.BOLD:Typeface.NORMAL);
            snippet.setText(GmailApi.plain(m.optString("snippet",t.optString("snippet"))));
        }
    }
    final class RowsAdapter extends BaseAdapter{
        public int getCount(){return rows.size()+(next.isEmpty()?0:1);}
        public Object getItem(int i){return i<rows.size()?rows.get(i):null;}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return i>=rows.size()?1:0;}
        public View getView(int i,View reuse,android.view.ViewGroup parent){
            if(i>=rows.size()){TextView b=reuse instanceof TextView?(TextView)reuse:text("",15,FG,true);b.setGravity(Gravity.CENTER);pad(b,12,16);b.setText(listLoading?"Loading…":"Load more");return b;}
            Cell cell=reuse!=null&&reuse.getTag() instanceof Cell?(Cell)reuse.getTag():new Cell();cell.bind(rows.get(i));return cell.view;
        }
    }
    void renderRows(){
        if(adapter==null||!opened.isEmpty())return;
        if(inboxProgress!=null)inboxProgress.setVisibility(listLoading?View.VISIBLE:View.GONE);
        empty.setText(listLoading?"Loading mail…":"No messages to display");adapter.notifyDataSetChanged();
    }
    JSONObject rowById(String id){for(JSONObject row:rows)if(id.equals(row.optString("id")))return row;return null;}
    void mergePage(List<JSONObject> incoming,boolean append){
        LinkedHashMap<String,JSONObject> map=new LinkedHashMap<>();if(append)for(JSONObject old:rows)map.put(old.optString("id"),old);
        for(JSONObject t:incoming){String id=t.optString("id");JSONObject old=rowById(id);map.put(id,old!=null&&HistoryCache.newer(old.optString("historyId"),t.optString("historyId"))?old:t);}
        rows.clear();rows.addAll(map.values());
    }
    void load(boolean append){
        if(api==null){connectScreen("Reconnect Gmail to continue.");return;}if(append&&(listLoading||next.isEmpty()))return;
        if(listTask!=null)listTask.cancel(true);listLoading=true;int gen=++listEpoch;String l=label,q=query,p=append?next:"";GmailApi c=api;boolean progressive=!append&&rows.isEmpty();
        if(opened.isEmpty()){banner(rows.isEmpty()?"Refreshing…":"Refreshing saved conversations…");renderRows();}
        listTask=listIo.submit(()->{try{
            GmailApi.Page result=c.list(l,q,p,progressive?partial->runOnUiThread(()->{
                if(destroyed||gen!=listEpoch||api!=c)return;mergePage(partial,false);renderRows();
            }):null);
            runOnUiThread(()->{if(destroyed||gen!=listEpoch||api!=c)return;listLoading=false;mergePage(result.threads,append);next=result.next;pageKnown=true;if(opened.isEmpty()){banner(rows.size()+" loaded");renderRows();}
                if(!append&&l.equals("INBOX")&&q.isEmpty()){
                    // Only a confirmed first-page inbox snapshot, never search results or full bodies.
                    final String account=email;final List<JSONObject> preview=new ArrayList<>(result.threads);
                    listIo.execute(()->{synchronized(snapshot){if(!destroyed&&api==c)snapshot.save(account,preview);}});
                }
            });
        }catch(Exception e){runOnUiThread(()->{if(destroyed||gen!=listEpoch||api!=c)return;listLoading=false;if(opened.isEmpty()){banner(problem(e));renderRows();}});}});
    }
    void open(String id){open(id,false);}
    void open(String id,boolean advancing){
        if(api==null||id.isEmpty())return;if(openTask!=null)openTask.cancel(true);
        int gen=++epoch;loading=true;opened=id;selected=null;GmailApi c=api;JSONObject row=rowById(id);
        JSONObject cached=c.cachedFull(id,row==null?"":row.optString("historyId"));
        if(advancing&&threadBody!=null)showOutgoing();else showReaderLoading(row,"Loading conversation…");
        openTask=reader.submit(()->{try{JSONObject t=cached!=null?cached:c.thread(id,true);if(cached==null)c.cacheFull(t);List<String> bodies=c.prepareBodies(t);MailDocument rendered=null;try{rendered=MailDocument.build(c,t,bodies);}catch(Exception ignored){}final MailDocument doc=rendered;runOnUiThread(()->presentThread(c,t,bodies,doc,gen));}
            catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch&&api==c){
                loading=false;showReaderLoading(row,problem(e));if(readerProgress!=null)readerProgress.setVisibility(View.GONE);root.addView(button("Retry",()->open(id)));
                if(e instanceof GmailApi.ApiError&&((GmailApi.ApiError)e).code==401)root.addView(button("Reconnect Gmail",this::reconnect));
            }});}});
    }
    void showReaderLoading(JSONObject row,String message){
        base();LinearLayout bar=row();addIcon(bar,R.drawable.ic_back,"Back to inbox",this::back);weighted(bar,text("Conversation",19,FG,true));root.addView(bar);line(root);
        if(row!=null){
            LinearLayout preview=col();pad(preview,16,14);JSONObject last=GmailApi.last(row);
            String subject=GmailApi.head(last,"Subject");preview.addView(text(subject.isEmpty()?"(No subject)":subject,23,FG,true));
            TextView sender=text(GmailApi.head(last,"From"),15,MUTED,false);pad(sender,0,8);preview.addView(sender);
            TextView snippet=text(GmailApi.plain(last.optString("snippet",row.optString("snippet"))),16,MUTED,false);snippet.setMaxLines(5);snippet.setEllipsize(TextUtils.TruncateAt.END);preview.addView(snippet);root.addView(preview);
        }
        status=text(message,14,MUTED,false);pad(status,16,12);root.addView(status);readerProgress=thinProgress();root.addView(readerProgress,new LinearLayout.LayoutParams(-1,dp(3)));
    }
    void showOutgoing(){
        // Gmail has confirmed the action. Leave the previous view as a dimmed transition,
        // but disable its controls immediately; no animation gates the network request.
        if(threadMore!=null)threadMore.setEnabled(false);
        if(threadTools!=null)for(int i=0;i<threadTools.getChildCount();i++)threadTools.getChildAt(i).setEnabled(false);
        banner("Loading next conversation…");
        if(threadBody!=null){
            threadBody.animate().cancel();
            if(ValueAnimator.areAnimatorsEnabled())threadBody.animate().alpha(0.35f).translationX(-dp(12)).setDuration(120).start();
            else threadBody.setAlpha(0.35f);
            if(readerProgress==null){readerProgress=thinProgress();int index=root.indexOfChild(status);root.addView(readerProgress,index<0?root.getChildCount():index+1,new LinearLayout.LayoutParams(-1,dp(3)));}
        }
    }
    void presentThread(GmailApi c,JSONObject t,List<String> bodies,MailDocument doc,int gen){
        if(destroyed||gen!=epoch||api!=c)return;loading=false;selected=t;showThread(t,bodies,doc);
        if(GmailApi.label(t,"UNREAD")){
            String id=t.optString("id");
            io.execute(()->{try{
                JSONObject update=c.modify(id,"","UNREAD");
                JSONObject full=GmailApi.smallThread(t)?GmailApi.withLabels(t,update):t;if(full!=t)c.cacheFull(full);
                runOnUiThread(()->{if(destroyed||api!=c)return;applyLabelsToRows(id,update);if(opened.equals(id)&&gen==epoch)selected=full;});
            }catch(Exception ignored){}});
        }
    }
    void applyLabelsToRows(String id,JSONObject update){
        for(int i=0;i<rows.size();i++){JSONObject t=rows.get(i);if(id.equals(t.optString("id"))&&!HistoryCache.newer(t.optString("historyId"),update.optString("historyId")))try{rows.set(i,GmailApi.withLabels(t,update));}catch(Exception ignored){}}
        renderRows();
    }
    void showThread(JSONObject t,List<String> decoded,MailDocument document){
        base();LinearLayout bar=row();addIcon(bar,R.drawable.ic_back,"Back to inbox",this::back);weighted(bar,text("Mail",20,FG,true));
        threadTools=row();addIcon(threadTools,R.drawable.ic_reply,"Reply",()->compose(t));addIcon(threadTools,R.drawable.ic_archive,"Archive",()->mutate(t,"","INBOX",false,false));
        addIcon(threadTools,label.equals("TRASH")?R.drawable.ic_restore:R.drawable.ic_trash,label.equals("TRASH")?"Restore":"Trash",()->mutate(t,"","",true,label.equals("TRASH")));bar.addView(threadTools);
        threadMore=icon(R.drawable.ic_more,"Conversation actions",()->threadActions(t));bar.addView(threadMore,new LinearLayout.LayoutParams(dp(48),dp(48)));root.addView(bar);line(root);
        if(document!=null){try{showFormatted(t,decoded,document);}catch(Exception ignored){disposeMailWeb();showPlain(t,decoded);}}else showPlain(t,decoded);
        status=text("",12,MUTED,false);pad(status,16,0);root.addView(status);animateIn(threadBody,8);
    }
    void showFormatted(JSONObject t,List<String> decoded,MailDocument doc){
        final GmailApi client=api;final int gen=epoch;WebView web=new WebView(this);mailWeb=web;activeDocument=doc;WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);settings.setDomStorageEnabled(false);settings.setDatabaseEnabled(false);settings.setSaveFormData(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setSupportMultipleWindows(false);settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(false);settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);
        CookieManager.getInstance().setAcceptCookie(false);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setBackgroundColor(BG);web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                if(doc.closed||!"GET".equals(request.getMethod()))return MailDocument.blocked();
                return doc.resource(request.getUrl().toString(),client);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                if(doc.closed||destroyed||gen!=epoch||loading||!request.isForMainFrame()||!request.hasGesture())return true;
                String url=request.getUrl().toString();MailDocument.AttachmentRef part=doc.attachments.get(url);
                if(part!=null){saveAttachment(part.msg,part.part);return true;}
                String external=HtmlMail.external(url);if(!external.isEmpty())try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(external)));}catch(Exception e){toast("No app can open this link");}return true;
            }
            @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
                if(view==mailWeb&&!destroyed&&epoch==gen){showThread(t,decoded,null);return true;}
                if(view.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)view.getParent()).removeView(view);view.destroy();return true;
            }
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));threadBody=web;
        web.loadDataWithBaseURL(HtmlMail.ORIGIN,doc.html,"text/html","UTF-8",null);
    }
    void showPlain(JSONObject t,List<String> decoded){
        ScrollView s=new ScrollView(this);LinearLayout content=col();pad(content,16,12);s.addView(content);root.addView(s,new LinearLayout.LayoutParams(-1,0,1));threadBody=s;
        JSONObject last=GmailApi.last(t);String subject=GmailApi.head(last,"Subject");content.addView(text(subject.isEmpty()?"(No subject)":subject,23,FG,true));JSONArray messages=GmailApi.messages(t);
        for(int i=0;i<messages.length();i++){JSONObject m=messages.optJSONObject(i);if(m==null)continue;LinearLayout section=col();pad(section,0,14);
            section.addView(text(GmailApi.head(m,"From"),15,FG,true));section.addView(text(GmailApi.head(m,"Date"),12,MUTED,false));TextView bodytext=text(i<decoded.size()?decoded.get(i):"",16,FG,false);bodytext.setTextIsSelectable(true);pad(bodytext,0,12);section.addView(bodytext);
            List<JSONObject> attachments=new ArrayList<>();GmailApi.attachments(m.optJSONObject("payload"),attachments);for(JSONObject a:attachments){String name=a.optString("filename","Attachment");section.addView(button("Save "+name,()->saveAttachment(m.optString("id"),a)));}content.addView(section);line(content);}
    }
    void threadActions(JSONObject t){if(loading||!opened.equals(t.optString("id")))return;boolean starred=GmailApi.label(t,"STARRED");String[] a={starred?"Remove star":"Star","Mark unread","Archive",label.equals("TRASH")?"Restore":"Move to Trash"};new AlertDialog.Builder(this).setItems(a,(d,i)->{if(i==0)mutate(t,starred?"":"STARRED",starred?"STARRED":"",false,false);if(i==1)mutate(t,"UNREAD","",false,false);if(i==2)mutate(t,"","INBOX",false,false);if(i==3)mutate(t,"","",true,label.equals("TRASH"));}).show();}
    static List<String> threadIds(List<JSONObject> threads){
        List<String> ids=new ArrayList<>();for(JSONObject item:threads)ids.add(item.optString("id"));return ids;
    }
    void mutate(JSONObject t,String add,String remove,boolean trash,boolean restore){
        String id=t.optString("id");
        if(api==null||loading||!id.equals(opened))return;
        loading=true;banner("Updating Gmail…");GmailApi c=api;int gen=epoch;
        final String actionLabel=label,actionQuery=query;
        final boolean advance=(trash&&!restore)||remove.equals("INBOX");
        io.execute(()->{try{JSONObject update=null;if(trash)c.trash(id,restore);else update=c.modify(id,add,remove);final JSONObject labels=update;
            runOnUiThread(()->{if(destroyed||api!=c)return;
                boolean sameList=label.equals(actionLabel)&&query.equals(actionQuery);
                boolean stillHere=gen==epoch&&id.equals(opened)&&sameList;
                List<String> before=threadIds(rows);
                String successor=stillHere&&advance?ConversationOrder.nextAfter(before,id):"";
                boolean wasLoading=listLoading;
                if(sameList){
                    // Discard any pre-mutation refresh, which could reinsert a processed row.
                    if(advance&&listLoading){listEpoch++;if(listTask!=null)listTask.cancel(true);listLoading=false;}
                    if(trash||(label.equals("INBOX")&&remove.equals("INBOX"))||(label.equals("STARRED")&&remove.equals("STARRED")))rows.removeIf(x->id.equals(x.optString("id")));
                    else if(labels!=null)applyLabelsToRows(id,labels);
                    renderRows();
                }
                if(advance){
                    // Serialize with pending snapshot writes so a cached inbox cannot resurrect the old row.
                    final boolean inbox=sameList&&label.equals("INBOX")&&query.isEmpty();
                    final List<JSONObject> preview=inbox?new ArrayList<>(rows):Collections.emptyList();
                    final String account=email;
                    listIo.execute(()->{synchronized(snapshot){if(!destroyed&&api==c){if(inbox)snapshot.save(account,preview);else snapshot.clear();}}});
                }
                if(stillHere){
                    loading=false;
                    if(advance&&!successor.isEmpty()){open(successor,true);return;}
                    if(advance&&before.contains(id)&&(!next.isEmpty()||!pageKnown||wasLoading)){
                        advancePage(c,new HashSet<>(before),id,GmailApi.last(t).optLong("internalDate",0));return;
                    }
                    showInbox();
                }
                if(opened.isEmpty()&&(!advance||rows.isEmpty()||wasLoading))load(false);
            });
        }catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch&&api==c){loading=false;banner(problem(e));}});}});
    }
    void advancePage(GmailApi c,Set<String> seen,String processed,long anchorMillis){
        // At a page boundary, keep the reader visible and retrieve the following page only.
        int gen=++epoch,listGen=++listEpoch;String l=label,q=query,p=next;
        if(listTask!=null)listTask.cancel(true);listLoading=true;loading=true;selected=null;
        if(threadBody!=null)showOutgoing();else showReaderLoading(null,"Loading next conversation…");
        listTask=listIo.submit(()->{try{
            String token=p;List<JSONObject> incoming=new ArrayList<>();String candidate="";
            // A warm/partial list may not have its page token yet. Skip rows already seen.
            for(int attempt=0;attempt<5;attempt++){
                GmailApi.Page page=c.list(l,q,token,null);
                List<JSONObject> eligible=new ArrayList<>(page.threads);
                if(p.isEmpty()&&anchorMillis>0)eligible.removeIf(x->GmailApi.last(x).optLong("internalDate",0)>anchorMillis);
                incoming.addAll(eligible);
                candidate=ConversationOrder.firstUnseen(threadIds(eligible),seen);
                String following=page.next;if(!candidate.isEmpty()||following.isEmpty()||following.equals(token)){token=following;break;}token=following;
            }
            final String chosen=candidate,following=token;
            runOnUiThread(()->{if(destroyed||api!=c||listGen!=listEpoch)return;
                listLoading=false;
                // The prior mutation is confirmed; don't bring its row back from a stale page.
                incoming.removeIf(x->processed.equals(x.optString("id")));
                mergePage(incoming,true);next=following;pageKnown=true;
                if(gen==epoch){if(!chosen.isEmpty())open(chosen,true);else{loading=false;showInbox();animateIn(inboxList,-8);}}
                else if(opened.isEmpty()){banner(rows.size()+" loaded");renderRows();}
            });
        }catch(Exception e){runOnUiThread(()->{if(destroyed||api!=c||listGen!=listEpoch)return;listLoading=false;
            if(gen==epoch){loading=false;showInbox();banner("Updated. Couldn't load the next conversation; refresh to continue.");}
            else if(opened.isEmpty()){banner(problem(e));renderRows();}
        });}});
    }
    void saveAttachment(String id,JSONObject p){if(loading)return;saveMsg=id;savePart=p;String mime=p.optString("mimeType","application/octet-stream");Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,p.optString("filename","attachment"));try{startActivityForResult(i,SAVE);}catch(Exception e){toast("No file picker available");}}
    EditText field(LinearLayout c,String hint,String value,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setTextSize(16);e.setSingleLine(!multi);e.setInputType(multi?android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:android.text.InputType.TYPE_CLASS_TEXT);if(multi){e.setMinLines(5);e.setGravity(Gravity.TOP);}c.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    void compose(JSONObject thread){
        if(api==null||composeOpen||loading)return;composeOpen=true;JSONObject m=thread==null?null:GmailApi.last(thread);String to="",sub="",mid="",refs="",threadId="";
        if(m!=null){String sender=GmailApi.head(m,"Reply-To");if(sender.isEmpty())sender=GmailApi.head(m,"From");try{to=MailMime.address(sender);if(to.equalsIgnoreCase(email))to=MailMime.recipients(GmailApi.head(m,"To"));}catch(IllegalArgumentException ignored){to="";}sub=GmailApi.head(m,"Subject");if(!sub.toLowerCase(Locale.ROOT).startsWith("re:"))sub="Re: "+sub;mid=GmailApi.head(m,"Message-ID");refs=GmailApi.head(m,"References");threadId=thread.optString("id");}
        final String messageId=mid,reference=(refs+" "+mid).trim(),tid=threadId;LinearLayout c=col();pad(c,18,6);ScrollView sv=new ScrollView(this);sv.addView(c);
        EditText recipient=field(c,"To (comma-separated)",to,false),cc=field(c,"Cc", "",false),bcc=field(c,"Bcc","",false),subject=field(c,"Subject",sub,false),message=field(c,"Message","",true);
        TextView notice=text("",13,MUTED,false);c.addView(notice);AlertDialog dialog=new AlertDialog.Builder(this).setTitle(thread==null?"New message":"Reply").setView(sv).setPositiveButton("Send",null).setNegativeButton("Cancel",null).create();
        dialog.setOnDismissListener(x->composeOpen=false);
        dialog.setOnShowListener(x->{Button send=dialog.getButton(AlertDialog.BUTTON_POSITIVE);send.setOnClickListener(v->{String raw;try{raw=MailMime.message(email,recipient.getText().toString(),cc.getText().toString(),bcc.getText().toString(),subject.getText().toString(),message.getText().toString(),messageId,reference);}catch(IllegalArgumentException e){notice.setText(e.getMessage());return;}GmailApi client=api;if(client==null){notice.setText("Reconnect Gmail first");return;}send.setEnabled(false);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);dialog.setCancelable(false);notice.setText("Sending…");io.execute(()->{try{client.send(raw,tid);runOnUiThread(()->{if(destroyed)return;dialog.dismiss();toast("Sent");if(opened.isEmpty())load(false);else open(opened);});}catch(Exception e){runOnUiThread(()->{if(destroyed)return;notice.setText(problem(e)+" If unsure, check Sent before retrying.");send.setEnabled(true);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);dialog.setCancelable(true);});}});});});dialog.show();
    }
    void back(){if(!opened.isEmpty()){epoch++;if(openTask!=null)openTask.cancel(true);loading=false;showInbox();animateIn(inboxList,-8);if((rows.isEmpty()||!pageKnown)&&!listLoading)load(false);}else super.onBackPressed();}
    @Override public void onBackPressed(){back();}
    @Override protected void onDestroy(){destroyed=true;disposeMailWeb();if(listTask!=null)listTask.cancel(true);if(openTask!=null)openTask.cancel(true);listIo.shutdownNow();reader.shutdownNow();io.shutdownNow();super.onDestroy();}
}
