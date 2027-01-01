package com.classicfoo.email;

import android.app.*;
import android.animation.ValueAnimator;
import android.accounts.Account;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import android.webkit.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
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
    final ExecutorService io=Executors.newSingleThreadExecutor(),archiveIo=Executors.newSingleThreadExecutor(),prefetchIo=Executors.newSingleThreadExecutor();
    final ExecutorService listIo=Executors.newSingleThreadExecutor(),reader=Executors.newFixedThreadPool(2);
    Future<?> listTask,openTask; Future<JSONObject> ahead; String aheadId=""; GmailApi aheadApi;
    final FastRemovalQueue<Removal> fastRemovals=new FastRemovalQueue<>(); final Set<WebView> deferredWebs=Collections.newSetFromMap(new IdentityHashMap<>()); boolean reconcileRemovals,mutationBusy,previewVisible; String shownId="";
    static final class Removal{final JSONObject row;final String previous,next;final int index;final boolean trash;Removal(JSONObject r,String p,String n,int i,boolean t){row=r;previous=p;next=n;index=i;trash=t;}}
    final List<JSONObject> rows=new ArrayList<>();
    final ForegroundInboxRefresh foregroundRefresh=new ForegroundInboxRefresh();
    final Handler handler=new Handler(Looper.getMainLooper());
    LinearLayout root,head,threadTools; TextView status,inboxStatus,emptyTitle,emptyDetail; LinearLayout emptyState; ImageView emptyIcon; SwipeRefreshLayout inboxRefresh; ListView inboxList; RowsAdapter adapter; EditText search;
    View threadBody,retiredBody; WebView mailWeb,retiredWeb; MailDocument activeDocument,retiredDocument; FrameLayout readerFrame; TextView readerStatus; ImageButton threadMore; ProgressBar readerProgress; boolean renderPending;
    volatile GmailApi api; InboxSnapshot snapshot; String email="",label="INBOX",query="",next="",opened="",resumeThread="";
    String listError=""; boolean loading,listLoading,pageKnown,authenticating,composeOpen,startingSession; volatile boolean destroyed; int epoch,listEpoch,scrollIndex,scrollOffset;
    Dialog composeDialog; JSONObject selected; String saveMsg; JSONObject savePart;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(String v,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(v);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    LinearLayout col(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    LinearLayout row(){LinearLayout c=new LinearLayout(this);c.setGravity(Gravity.CENTER_VERTICAL);return c;}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    void line(LinearLayout p){View v=new View(this);v.setBackgroundColor(LINE);p.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    Button button(String label,Runnable run){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextColor(FG);b.setOnClickListener(v->run.run());return b;}
    GradientDrawable iconCircle(int color){GradientDrawable d=new GradientDrawable();d.setShape(GradientDrawable.OVAL);d.setColor(color);return d;}
    ImageButton icon(int res,String desc,Runnable run){
        ImageButton b=new ImageButton(this);b.setImageResource(res);b.setScaleType(ImageView.ScaleType.CENTER);
        b.setImageTintList(ColorStateList.valueOf(FG));
        StateListDrawable resting=new StateListDrawable();resting.addState(new int[]{android.R.attr.state_focused},iconCircle(0xffeeeeee));resting.addState(new int[]{},iconCircle(Color.TRANSPARENT));
        // Native ripple finishes on finger release independently of network work.
        // Avoid a scale animator or activated state that can linger on a busy UI.
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),resting,iconCircle(Color.WHITE)));
        b.setContentDescription(desc);b.setTooltipText(desc);b.setOnClickListener(v->run.run());return b;
    }
    void addIcon(LinearLayout p,int res,String desc,Runnable r){p.addView(icon(res,desc,r),new LinearLayout.LayoutParams(dp(48),dp(48)));}
    void weighted(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void base(){disposeMailWeb();shownId="";previewVisible=false;readerFrame=null;readerStatus=null;threadTools=null;threadMore=null;inboxRefresh=null;inboxStatus=null;readerProgress=null;root=col();root.setBackgroundColor(BG);if(Build.VERSION.SDK_INT>=35){root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(s.left,s.top,s.right,s.bottom);return i;});}setContentView(root);root.requestApplyInsets();}
    void removeBody(View body,WebView web,MailDocument document){
        if(document!=null)document.closed=true;
        if(body!=null){body.animate().cancel();if(body.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)body.getParent()).removeView(body);}
        if(web!=null){try{web.stopLoading();}catch(Exception ignored){}web.destroy();}
    }
    void disposeRetired(){View body=retiredBody;WebView web=retiredWeb;MailDocument doc=retiredDocument;retiredBody=null;retiredWeb=null;retiredDocument=null;removeBody(body,web,doc);}
    void disposeMailWeb(){renderPending=false;View body=threadBody;WebView web=mailWeb;MailDocument doc=activeDocument;threadBody=null;mailWeb=null;activeDocument=null;removeBody(body,web,doc);disposeRetired();}
    void destroyDeferred(WebView web){if(deferredWebs.remove(web)){try{web.stopLoading();}catch(Exception ignored){}web.destroy();}}
    void detachForPreview(View body,WebView web,MailDocument doc){
        if(doc!=null)doc.closed=true;
        if(body!=null){body.animate().cancel();if(body.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)body.getParent()).removeView(body);}
        // Let the new native metadata preview draw before the expensive WebView teardown.
        if(web!=null){deferredWebs.add(web);handler.postDelayed(()->destroyDeferred(web),32);}
    }
    void releaseForPreview(){renderPending=false;View body=threadBody,old=retiredBody;WebView web=mailWeb,oldWeb=retiredWeb;MailDocument doc=activeDocument,oldDoc=retiredDocument;threadBody=null;mailWeb=null;activeDocument=null;retiredBody=null;retiredWeb=null;retiredDocument=null;detachForPreview(body,web,doc);detachForPreview(old,oldWeb,oldDoc);}
    void animateIn(View view,int offset){
        if(view==null||!ValueAnimator.areAnimatorsEnabled())return;
        view.setAlpha(0.72f);view.setTranslationX(dp(offset));
        view.animate().alpha(1f).translationX(0f).setDuration(150).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    ProgressBar thinProgress(){ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);p.setIndeterminate(true);p.setIndeterminateTintList(ColorStateList.valueOf(MUTED));return p;}
    void banner(String value){if(status!=null){status.setText(value);if(status==readerStatus)status.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);}}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String saved(){return getPreferences(MODE_PRIVATE).getString("account","");}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);snapshot=new InboxSnapshot(this);
        if(saved().isEmpty()){connectScreen("");return;}
        // Existing account: render the inbox chrome, not the account setup form.
        // Do not read or display cached mail until Gmail verifies account identity.
        startingSession=true;listLoading=true;showInbox();authorize();
    }
    @Override protected void onResume(){super.onResume();foregroundRefresh.resumed();maybeRefreshReturningInbox();}
    @Override protected void onPause(){foregroundRefresh.paused();super.onPause();}
    @Override protected void onStop(){foregroundRefresh.stopped();super.onStop();}
    void maybeRefreshReturningInbox(){
        boolean visible=isInbox()&&opened.isEmpty()&&inboxRefresh!=null;
        boolean busy=destroyed||api==null||authenticating||startingSession||listLoading||composeOpen||mutationBusy||fastRemovals.size()>0;
        if(foregroundRefresh.ready(visible,busy))refreshInbox();
    }
    void authFailure(String error){
        authenticating=false;
        if(destroyed)return;
        if(startingSession){startingSession=false;listLoading=false;connectScreen(error);}
        else banner(error);
    }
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
        if(authenticating||destroyed)return;authenticating=true;if(!startingSession)banner("Connecting to Google…");
        AuthorizationRequest.Builder b=AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(SCOPE)));
        String account=saved();if(!account.isEmpty())b.setAccount(new Account(account,"com.google"));
        Identity.getAuthorizationClient(this).authorize(b.build()).addOnSuccessListener(this,r->{
            if(r.hasResolution()){try{startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}catch(Exception e){authFailure("Couldn't open Google authorization.");}}
            else authorized(r);
        }).addOnFailureListener(this,e->authFailure("Google authorization unavailable. Check the account and app registration."));
    }
    void authorized(AuthorizationResult result){
        authenticating=false;String token=result.getAccessToken();
        if(token==null||token.isEmpty()||!result.getGrantedScopes().contains(SCOPE)){authFailure("Gmail permission was not granted.");return;}
        final GmailApi client=new GmailApi(token);final String expected=saved();
        if(!expected.isEmpty())client.session.setRenew(new GoogleTokenRenewal(this,expected,SCOPE));
        authenticating=true;if(!startingSession)banner("Checking Gmail account…");
        io.execute(()->{try{
            String addr=client.profile();
            if(!expected.isEmpty()&&!expected.equalsIgnoreCase(addr))throw new IOException("Account changed");
            client.session.setRenew(new GoogleTokenRenewal(this,addr,SCOPE));
            List<JSONObject> cached=snapshot.load(addr);client.seedMetadata(cached);
            runOnUiThread(()->{if(destroyed)return;boolean reuseInbox=startingSession&&inboxRefresh!=null;authenticating=false;startingSession=false;fastRemovals.reset();reconcileRemovals=false;api=client;email=addr;getPreferences(MODE_PRIVATE).edit().putString("account",addr).apply();
                rows.clear();next="";pageKnown=false;listError="";scrollIndex=scrollOffset=0;opened="";selected=null;
                label="INBOX";query="";rows.addAll(cached);if(reuseInbox){enableInboxControls(true);renderRows();}else showInbox();load(false);
                String resume=resumeThread;resumeThread="";if(!resume.isEmpty())open(resume);
            });
        }catch(Exception e){runOnUiThread(()->authFailure(problem(e)));}});

    }
    String problem(Exception e){if(e instanceof GmailApi.ApiError){int c=((GmailApi.ApiError)e).code;if(c==401)return "Google needs you to reconnect Gmail.";if(c==403)return "Gmail access denied. Check Google permission and API setup.";if(c==429)return "Too many requests. Try again shortly.";return "Gmail request failed ("+c+"). Try again.";}return "Couldn't reach Gmail. Check your connection and try again.";}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);
        if(req==AUTH){authenticating=false;if(result!=RESULT_OK||data==null){authFailure("Sign-in cancelled.");return;}try{authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}catch(Exception e){authFailure("Google could not authorize Gmail.");}}
        if(req==SAVE&&result==RESULT_OK&&data!=null&&data.getData()!=null&&savePart!=null){Uri out=data.getData();JSONObject part=savePart;String msg=saveMsg;GmailApi c=api;savePart=null;saveMsg=null;if(c==null)return;io.execute(()->{try{byte[] bytes=c.attachment(msg,part);try(OutputStream os=getContentResolver().openOutputStream(out,"w")){if(os==null)throw new IOException();os.write(bytes);}runOnUiThread(()->toast("Attachment saved"));}catch(Exception e){runOnUiThread(()->toast("Couldn't save attachment."));}});}
    }
    String folder(){switch(label){case "INBOX":return "Inbox";case "SENT":return "Sent";case "STARRED":return "Starred";case "TRASH":return "Trash";default:return "All mail";}}
    void showInbox(){
        opened="";selected=null;mutationBusy=false;base();
        root.setFocusableInTouchMode(true);root.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);root.requestFocus();head=row();pad(head,8,2);addIcon(head,R.drawable.ic_menu,"Folders and account",this::folders);
        TextView title=text(query.isEmpty()?folder():"Search",25,FG,true);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);weighted(head,title);
        addIcon(head,R.drawable.ic_compose,"Compose",()->compose(null));root.addView(head);
        LinearLayout sr=row();GradientDrawable fieldBg=new GradientDrawable();fieldBg.setColor(0xffeeeeee);fieldBg.setCornerRadius(dp(14));sr.setBackground(fieldBg);sr.setPadding(dp(12),0,dp(2),0);
        search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(FG);search.setHintTextColor(MUTED);search.setHint("Search mail");search.setText(query);search.setBackground(null);search.setPadding(0,0,0,0);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);sr.addView(search,new LinearLayout.LayoutParams(0,dp(48),1));
        search.setOnEditorActionListener((v,a,event)->{if(a==EditorInfo.IME_ACTION_SEARCH){doSearch();return true;}return false;});
        addIcon(sr,R.drawable.ic_search,"Search",this::doSearch);
        LinearLayout.LayoutParams searchParams=new LinearLayout.LayoutParams(-1,dp(48));searchParams.setMargins(dp(16),dp(4),dp(16),dp(10));root.addView(sr,searchParams);
        inboxStatus=text("",12,MUTED,false);inboxStatus.setPadding(dp(16),dp(4),dp(16),dp(6));inboxStatus.setVisibility(View.GONE);root.addView(inboxStatus);status=inboxStatus;
        line(root);
        inboxRefresh=new SwipeRefreshLayout(this);inboxRefresh.setColorSchemeColors(FG);inboxRefresh.setProgressBackgroundColorSchemeColor(Color.WHITE);
        FrameLayout container=new FrameLayout(this);inboxList=new ListView(this);
        inboxList.setDivider(new android.graphics.drawable.ColorDrawable(LINE));inboxList.setDividerHeight(dp(1));inboxList.setCacheColorHint(Color.TRANSPARENT);
        emptyState=col();emptyState.setGravity(Gravity.CENTER);pad(emptyState,30,16);
        emptyIcon=new ImageView(this);emptyIcon.setImageResource(R.drawable.ic_inbox);emptyIcon.setImageTintList(ColorStateList.valueOf(0xff999999));emptyIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);emptyState.addView(emptyIcon,new LinearLayout.LayoutParams(dp(44),dp(44)));
        emptyTitle=text("",17,FG,true);emptyTitle.setGravity(Gravity.CENTER);emptyTitle.setPadding(0,dp(14),0,0);emptyState.addView(emptyTitle);
        emptyDetail=text("",13,MUTED,false);emptyDetail.setGravity(Gravity.CENTER);emptyDetail.setPadding(0,dp(6),0,0);emptyState.addView(emptyDetail);
        container.addView(inboxList,new FrameLayout.LayoutParams(-1,-1));container.addView(emptyState,new FrameLayout.LayoutParams(-1,-1));inboxList.setEmptyView(emptyState);
        inboxRefresh.addView(container,new ViewGroup.LayoutParams(-1,-1));
        inboxRefresh.setOnChildScrollUpCallback((layout,child)->inboxList!=null&&inboxList.isShown()&&inboxList.canScrollVertically(-1));
        inboxRefresh.setOnRefreshListener(this::refreshInbox);
        root.addView(inboxRefresh,new LinearLayout.LayoutParams(-1,0,1));adapter=new RowsAdapter();inboxList.setAdapter(adapter);
        inboxList.setOnItemClickListener((parent,view,position,id)->{if(position>=rows.size()){load(true);return;}rememberPosition();open(rows.get(position).optString("id"));});
        if(startingSession)enableInboxControls(false);
        root.setFocusableInTouchMode(true);root.requestFocus();
        renderRows();ListView current=inboxList;current.post(()->{if(current==inboxList&&opened.isEmpty()){if(!rows.isEmpty())current.setSelectionFromTop(Math.min(scrollIndex,rows.size()-1),scrollOffset);maybeRefreshReturningInbox();}});
    }
    void enableInboxControls(boolean enabled){
        // Keep the same inbox views through successful authorization; no replacement-screen flash.
        for(int i=0;i<head.getChildCount();i++)head.getChildAt(i).setEnabled(enabled);
        if(search.getParent() instanceof ViewGroup){ViewGroup sr=(ViewGroup)search.getParent();for(int i=0;i<sr.getChildCount();i++)sr.getChildAt(i).setEnabled(enabled);}
        inboxRefresh.setEnabled(enabled);inboxList.setEnabled(enabled);
    }
    void refreshInbox(){if(startingSession||api==null||!opened.isEmpty()||listLoading)return;rememberPosition();load(false);}
    void resetList(){
        listEpoch++;if(listTask!=null)listTask.cancel(true);listLoading=false;pageKnown=false;listError="";rows.clear();next="";scrollIndex=scrollOffset=0;
    }
    void rememberPosition(){if(inboxList!=null){scrollIndex=inboxList.getFirstVisiblePosition();View first=inboxList.getChildAt(0);scrollOffset=first==null?0:first.getTop();}}
    void doSearch(){if(startingSession||api==null)return;query=search.getText().toString().trim();label="";((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);resetList();showInbox();load(false);}
    GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    void hideKeyboard(View v){if(v!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);}
    View menuRow(int res,String title,boolean active,Runnable action){
        LinearLayout item=row();item.setMinimumHeight(dp(48));item.setPadding(dp(14),dp(4),dp(12),dp(4));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),rounded(active?0xffe9e9e9:Color.TRANSPARENT,10),rounded(Color.WHITE,10)));
        ImageView symbol=new ImageView(this);symbol.setImageResource(res);symbol.setImageTintList(ColorStateList.valueOf(FG));symbol.setScaleType(ImageView.ScaleType.CENTER_INSIDE);symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(symbol,new LinearLayout.LayoutParams(dp(22),dp(22)));TextView name=text(title,15,FG,active);name.setPadding(dp(15),0,0,0);weighted(item,name);
        item.setContentDescription(title+(active?", selected":""));item.setFocusable(true);item.setOnClickListener(v->action.run());return item;
    }
    void menuSection(LinearLayout content,String name){TextView heading=text(name,11,MUTED,true);heading.setPadding(dp(14),dp(14),dp(8),dp(5));content.addView(heading);}
    void folders(){
        if(startingSession||api==null)return;
        hideKeyboard(search);if(search!=null)search.clearFocus();
        Dialog drawer=new Dialog(this);drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content=col();content.setPadding(dp(12),dp(14),dp(12),dp(14));content.setBackgroundColor(BG);
        LinearLayout header=row();TextView title=text("Mail",25,FG,true);title.setPadding(dp(12),0,0,0);weighted(header,title);addIcon(header,R.drawable.ic_x,"Close menu",drawer::dismiss);content.addView(header);
        TextView account=text(email,13,MUTED,false);account.setMaxLines(2);account.setEllipsize(TextUtils.TruncateAt.END);account.setPadding(dp(12),dp(3),dp(12),dp(16));content.addView(account);line(content);
        menuSection(content,"FOLDERS");String[] names={"Inbox","Starred","Sent","All mail","Trash"};String[] ids={"INBOX","STARRED","SENT","","TRASH"};int[] icons={R.drawable.ic_inbox,R.drawable.ic_star,R.drawable.ic_send,R.drawable.ic_mail_stack,R.drawable.ic_trash};
        for(int i=0;i<ids.length;i++){final String target=ids[i];content.addView(menuRow(icons[i],names[i],label.equals(target)&&query.isEmpty(),()->{drawer.dismiss();if(label.equals(target)&&query.isEmpty())return;label=target;query="";resetList();showInbox();load(false);}));}
        menuSection(content,"ACCOUNT");content.addView(menuRow(R.drawable.ic_refresh,"Refresh",false,()->{drawer.dismiss();refreshInbox();}));
        content.addView(menuRow(R.drawable.ic_link,"Reconnect Gmail",false,()->{drawer.dismiss();reconnect();}));
        content.addView(menuRow(R.drawable.ic_logout,"Disconnect",false,()->{drawer.dismiss();new AlertDialog.Builder(this).setMessage("Disconnect Mail and clear the local session? Your Gmail messages will remain in Google.").setPositiveButton("Disconnect",(x,y)->{epoch++;api=null;foregroundRefresh.reset();fastRemovals.reset();reconcileRemovals=false;resetList();selected=null;email="";loading=false;snapshot.clear();resumeThread="";getPreferences(MODE_PRIVATE).edit().clear().apply();connectScreen("");}).setNegativeButton("Cancel",null).show();}));
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);scroll.addView(content);drawer.setContentView(scroll);drawer.setCanceledOnTouchOutside(true);drawer.show();
        Window w=drawer.getWindow();if(w!=null){w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));w.setGravity(Gravity.START|Gravity.TOP);w.setLayout(Math.min(dp(320),Math.round(getResources().getDisplayMetrics().widthPixels*.86f)),WindowManager.LayoutParams.MATCH_PARENT);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.30f);}
    }
    void reconnect(){
        if(authenticating||destroyed)return;
        resumeThread=opened;api=null;foregroundRefresh.reset();fastRemovals.reset();reconcileRemovals=false;resetList();epoch++;if(openTask!=null)openTask.cancel(true);loading=false;connectScreen("");authorize();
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
        if(adapter==null||inboxRefresh==null||!opened.isEmpty())return;
        if(inboxRefresh.isRefreshing()!=listLoading)inboxRefresh.setRefreshing(listLoading);
        int pending=fastRemovals.size();
        InboxPresentation state=InboxPresentation.resolve(query,label,listLoading,pageKnown,listError,pending,adapter.getCount()>0);
        inboxStatus.setText(state.banner);inboxStatus.setVisibility(state.banner.isEmpty()?View.GONE:View.VISIBLE);
        emptyTitle.setText(state.title);emptyDetail.setText(state.detail);
        emptyIcon.setVisibility(state.showIcon?View.VISIBLE:View.INVISIBLE);
        adapter.notifyDataSetChanged();
    }
    JSONObject rowById(String id){for(JSONObject row:rows)if(id.equals(row.optString("id")))return row;return null;}
    void mergePage(List<JSONObject> incoming,boolean append){
        LinkedHashMap<String,JSONObject> map=new LinkedHashMap<>();if(append)for(JSONObject old:rows)map.put(old.optString("id"),old);
        for(JSONObject t:incoming){String id=t.optString("id");if(isInbox()&&fastRemovals.suppressed(id))continue;JSONObject old=rowById(id);map.put(id,old!=null&&HistoryCache.newer(old.optString("historyId"),t.optString("historyId"))?old:t);}
        rows.clear();rows.addAll(map.values());if(isInbox())rows.removeIf(t->fastRemovals.suppressed(t.optString("id")));
    }
    void load(boolean append){
        if(api==null){connectScreen("Reconnect Gmail to continue.");return;}if(append&&(listLoading||next.isEmpty()))return;if(!append&&isInbox()){foregroundRefresh.inboxRequestStarted();fastRemovals.clearConfirmedIfIdle();}
        if(listTask!=null)listTask.cancel(true);listLoading=true;listError="";int gen=++listEpoch;String l=label,q=query,p=append?next:"";GmailApi c=api;boolean progressive=!append&&rows.isEmpty();
        if(opened.isEmpty())renderRows();
        listTask=listIo.submit(()->{try{
            GmailApi.Page result=c.list(l,q,p,progressive?partial->runOnUiThread(()->{
                if(destroyed||gen!=listEpoch||api!=c)return;mergePage(partial,false);renderRows();
            }):null);
            runOnUiThread(()->{if(destroyed||gen!=listEpoch||api!=c)return;listLoading=false;listError="";mergePage(result.threads,append);next=result.next;pageKnown=true;if(opened.isEmpty())renderRows();
                if(!append&&l.equals("INBOX")&&q.isEmpty()&&fastRemovals.size()==0){
                    // Only a confirmed first-page inbox snapshot, never search results or full bodies.
                    final String account=email;final List<JSONObject> preview=new ArrayList<>(rows);
                    listIo.execute(()->{synchronized(snapshot){if(!destroyed&&api==c)snapshot.save(account,preview);}});
                }
                maybeRefreshReturningInbox();
            });
        }catch(Exception e){runOnUiThread(()->{if(destroyed||gen!=listEpoch||api!=c)return;listLoading=false;listError=problem(e);if(opened.isEmpty())renderRows();maybeRefreshReturningInbox();});}});
    }
    boolean isInbox(){return label.equals("INBOX")&&query.isEmpty();}
    void open(String id){open(id,false);}
    void open(String id,boolean advancing){
        if(api==null||id.isEmpty())return;if(openTask!=null)openTask.cancel(true);
        int gen=++epoch;loading=true;mutationBusy=false;opened=id;selected=null;GmailApi c=api;JSONObject row=rowById(id);
        JSONObject cached=c.cachedFull(id,row==null?"":row.optString("historyId"));
        Future<JSONObject> prefetched=ahead!=null&&aheadApi==c&&aheadId.equals(id)?ahead:null;
        if(ahead!=null&&prefetched==null)ahead.cancel(true);ahead=null;aheadId="";aheadApi=null;
        if(isInbox()&&row!=null)showPreview(row);else if(advancing&&threadBody!=null)showOutgoing();else showReaderLoading(row,"Loading conversation…");
        openTask=reader.submit(()->{try{
            JSONObject t=cached;
            if(t==null&&prefetched!=null)try{t=prefetched.get();if(t!=null&&row!=null&&HistoryCache.newer(row.optString("historyId"),t.optString("historyId")))t=null;}catch(ExecutionException|CancellationException ignored){}
            if(Thread.currentThread().isInterrupted())return;
            if(t==null)t=c.thread(id,true);c.cacheFull(t);List<String> bodies=c.prepareBodies(t);MailDocument rendered=null;try{rendered=MailDocument.build(c,t,bodies);}catch(Exception ignored){}
            final JSONObject completed=t;final MailDocument doc=rendered;runOnUiThread(()->presentThread(c,completed,bodies,doc,gen,advancing));
        }catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch&&api==c){
            loading=false;if(isInbox()&&row!=null){showPreview(row);loading=false;banner(problem(e)+" Tap to retry.");readerStatus.setOnClickListener(v->{if(e instanceof GmailApi.ApiError&&((GmailApi.ApiError)e).code==401)reconnect();else open(id);});readerProgress.setVisibility(View.GONE);}
            else{showReaderLoading(row,problem(e));if(readerProgress!=null)readerProgress.setVisibility(View.GONE);root.addView(button("Retry",()->open(id)));if(e instanceof GmailApi.ApiError&&((GmailApi.ApiError)e).code==401)root.addView(button("Reconnect Gmail",this::reconnect));}
        }});}});
    }
    void preloadNext(GmailApi c,String id){
        String nextId=ConversationOrder.nextAfter(threadIds(rows),id);if(nextId.isEmpty()||!isInbox())return;JSONObject row=rowById(nextId);if(row==null||c.cachedFull(nextId,row.optString("historyId"))!=null)return;
        if(ahead!=null)ahead.cancel(true);aheadId=nextId;aheadApi=c;
        ahead=prefetchIo.submit(()->{JSONObject t=c.thread(nextId,true);c.cacheFull(t);return t;});
    }
    void showPreview(JSONObject row){
        if(readerFrame==null)buildReaderChrome();else releaseForPreview();readerStatus.setOnClickListener(null);readerStatus.setClickable(false);
        LinearLayout preview=col();pad(preview,16,14);preview.setBackgroundColor(BG);JSONObject last=GmailApi.last(row);
        String subject=GmailApi.head(last,"Subject");preview.addView(text(subject.isEmpty()?"(No subject)":subject,23,FG,true));
        TextView sender=text(GmailApi.head(last,"From"),15,MUTED,false);pad(sender,0,8);preview.addView(sender);
        TextView snippet=text(GmailApi.plain(last.optString("snippet",row.optString("snippet"))),16,FG,false);snippet.setMaxLines(8);snippet.setEllipsize(TextUtils.TruncateAt.END);preview.addView(snippet);
        selected=row;shownId="";previewVisible=true;bindReaderActions(row);attachReaderBody(preview);preview.setVisibility(View.VISIBLE);
        final String previewId=row.optString("id");final int previewGen=epoch;
        // Require a visible preview frame before accepting another removal tap.
        // This prevents rapid double-taps from applying to a not-yet-drawn email.
        preview.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){@Override public boolean onPreDraw(){if(preview.getViewTreeObserver().isAlive())preview.getViewTreeObserver().removeOnPreDrawListener(this);if(!destroyed&&epoch==previewGen&&opened.equals(previewId)&&preview.getParent()!=null)shownId=previewId;return true;}});
        banner(fastRemovals.size()>0?"Saving "+fastRemovals.size()+" · Loading conversation…":"Loading conversation…");readerProgress.setVisibility(View.VISIBLE);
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
    void beginMutationFeedback(String add,String remove,boolean trash,boolean restore){
        // The loading flag in the action handlers prevents duplicate operations;
        // the icon's visual state is left alone so its native ripple can finish.
        banner(trash?(restore?"Restoring…":"Moving to Trash…"):remove.equals("INBOX")?"Archiving…":add.equals("STARRED")?"Starring…":remove.equals("STARRED")?"Removing star…":add.equals("UNREAD")?"Marking unread…":"Updating Gmail…");
        if(readerProgress!=null)readerProgress.setVisibility(View.VISIBLE);
    }
    void endMutationFeedback(){if(readerProgress!=null)readerProgress.setVisibility(View.GONE);}
    void showOutgoing(){
        // Preserve the toolbar and previous reader unchanged while the next loads.
        banner("Loading next conversation…");if(readerProgress!=null)readerProgress.setVisibility(View.VISIBLE);
    }
    void presentThread(GmailApi c,JSONObject t,List<String> bodies,MailDocument doc,int gen,boolean advancing){
        if(destroyed||gen!=epoch||api!=c)return;selected=t;showThread(t,bodies,doc,advancing);preloadNext(c,t.optString("id"));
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
    void bindReaderActions(JSONObject t){
        // The same views survive auto-advance. Only the action targets change.
        // Replacing the toolbar while a ripple is playing makes the effect stutter.
        boolean trashFolder=label.equals("TRASH");
        if(threadTools.getChildCount()!=3){
            threadTools.removeAllViews();addIcon(threadTools,R.drawable.ic_reply,"Reply",()->{});addIcon(threadTools,R.drawable.ic_archive,"Archive",()->{});addIcon(threadTools,trashFolder?R.drawable.ic_restore:R.drawable.ic_trash,trashFolder?"Restore":"Trash",()->{});
        }
        threadTools.getChildAt(0).setOnClickListener(v->compose(t));threadTools.getChildAt(1).setOnClickListener(v->mutate(t,"","INBOX",false,false));threadTools.getChildAt(2).setOnClickListener(v->mutate(t,"","",true,trashFolder));
        threadMore.setOnClickListener(v->threadActions(t));
    }
    void buildReaderChrome(){
        base();LinearLayout bar=row();addIcon(bar,R.drawable.ic_back,"Back to inbox",this::back);weighted(bar,text("Mail",20,FG,true));
        threadTools=row();bar.addView(threadTools);threadMore=icon(R.drawable.ic_more,"Conversation actions",()->{});bar.addView(threadMore,new LinearLayout.LayoutParams(dp(48),dp(48)));root.addView(bar);line(root);
        readerFrame=new FrameLayout(this);readerFrame.setBackgroundColor(BG);root.addView(readerFrame,new LinearLayout.LayoutParams(-1,0,1));
        readerStatus=text("",12,MUTED,false);readerStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);readerStatus.setBackgroundColor(BG);pad(readerStatus,10,6);readerFrame.addView(readerStatus,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        status=readerStatus;readerProgress=thinProgress();readerFrame.addView(readerProgress,new FrameLayout.LayoutParams(-1,dp(3),Gravity.TOP));
    }
    void showThread(JSONObject t,List<String> decoded,MailDocument document,boolean advancing){
        final int gen=epoch;loading=true;
        boolean reuse=(advancing||previewVisible)&&readerFrame!=null&&threadBody!=null;
        if(reuse){disposeRetired();retiredBody=threadBody;retiredWeb=mailWeb;retiredDocument=activeDocument;if(retiredDocument!=null)retiredDocument.closed=true;threadBody=null;mailWeb=null;activeDocument=null;}
        else buildReaderChrome();
        previewVisible=false;bindReaderActions(t);renderPending=true;
        banner(fastRemovals.size()>0?"Saving "+fastRemovals.size()+" · Loading conversation…":"Loading conversation…");readerProgress.setVisibility(View.VISIBLE);
        if(document!=null){try{showFormatted(t,decoded,document,gen);}catch(Exception ignored){fallbackReader(t,decoded,gen);}}else fallbackReader(t,decoded,gen);
    }
    void attachReaderBody(View body){
        threadBody=body;body.setVisibility(View.INVISIBLE);body.setAlpha(1f);readerFrame.addView(body,new FrameLayout.LayoutParams(-1,-1));
        readerStatus.bringToFront();readerProgress.bringToFront();
    }
    void revealReader(View incoming,int gen){
        if(destroyed||gen!=epoch||threadBody!=incoming||!renderPending)return;
        renderPending=false;banner(fastRemovals.size()>0?"Saving "+fastRemovals.size()+" change(s)…":"");readerProgress.setVisibility(View.GONE);
        // The outgoing view remains fully opaque underneath the incoming one.
        // A single compositor-only fade begins only when the new WebView can draw.
        boolean fade=retiredBody!=null&&ValueAnimator.areAnimatorsEnabled();
        incoming.setAlpha(fade?0f:1f);incoming.setVisibility(View.VISIBLE);
        Runnable finished=()->{if(destroyed||gen!=epoch||threadBody!=incoming)return;disposeRetired();incoming.setAlpha(1f);if(incoming instanceof WebView)((WebView)incoming).getSettings().setOffscreenPreRaster(false);shownId=opened;loading=false;};
        if(fade)incoming.animate().alpha(1f).setDuration(180).setInterpolator(new android.view.animation.DecelerateInterpolator()).withEndAction(finished).start();else finished.run();
    }
    void fallbackReader(JSONObject t,List<String> decoded,int gen){
        if(destroyed||gen!=epoch)return;
        View old=threadBody;WebView web=mailWeb;MailDocument doc=activeDocument;threadBody=null;mailWeb=null;activeDocument=null;removeBody(old,web,doc);
        renderPending=true;View body=plainReader(t,decoded);attachReaderBody(body);revealReader(body,gen);
    }
    void showFormatted(JSONObject t,List<String> decoded,MailDocument doc,int gen){
        final GmailApi client=api;WebView web=new WebView(this);mailWeb=web;activeDocument=doc;WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);settings.setDomStorageEnabled(false);settings.setDatabaseEnabled(false);settings.setSaveFormData(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setSupportMultipleWindows(false);settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(false);settings.setBuiltInZoomControls(true);settings.setDisplayZoomControls(false);settings.setOffscreenPreRaster(true);
        CookieManager.getInstance().setAcceptCookie(false);CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setBackgroundColor(BG);web.setWebViewClient(new WebViewClient(){
            boolean requested;
            void visualReady(WebView view){
                if(requested||destroyed||gen!=epoch||view!=mailWeb||!renderPending)return;requested=true;
                view.postVisualStateCallback(gen,new WebView.VisualStateCallback(){@Override public void onComplete(long id){revealReader(view,gen);}});
            }
            @Override public void onPageCommitVisible(WebView view,String url){visualReady(view);}
            @Override public void onPageFinished(WebView view,String url){visualReady(view);}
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
                if(deferredWebs.contains(view)){destroyDeferred(view);return true;}if(view==retiredWeb){disposeRetired();return true;}
                if(view==mailWeb&&!destroyed&&epoch==gen){fallbackReader(t,decoded,gen);return true;}
                if(view.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)view.getParent()).removeView(view);view.destroy();return true;
            }
        });
        attachReaderBody(web);web.loadDataWithBaseURL(HtmlMail.ORIGIN,doc.html,"text/html","UTF-8",null);
        // Normally visual readiness arrives immediately after layout, without waiting for images.
        // On an older WebView that fails to callback, reveal existing content or use plain text.
        handler.postDelayed(()->{if(destroyed||gen!=epoch||web!=mailWeb||!renderPending)return;if(web.getContentHeight()>0)revealReader(web,gen);else fallbackReader(t,decoded,gen);},3500);
    }
    View plainReader(JSONObject t,List<String> decoded){
        ScrollView s=new ScrollView(this);s.setBackgroundColor(BG);LinearLayout content=col();pad(content,16,12);s.addView(content);
        JSONObject last=GmailApi.last(t);String subject=GmailApi.head(last,"Subject");content.addView(text(subject.isEmpty()?"(No subject)":subject,23,FG,true));JSONArray messages=GmailApi.messages(t);
        for(int i=0;i<messages.length();i++){JSONObject m=messages.optJSONObject(i);if(m==null)continue;LinearLayout section=col();pad(section,0,14);
            section.addView(text(GmailApi.head(m,"From"),15,FG,true));section.addView(text(GmailApi.head(m,"Date"),12,MUTED,false));TextView bodytext=text(i<decoded.size()?decoded.get(i):"",16,FG,false);bodytext.setTextIsSelectable(true);pad(bodytext,0,12);section.addView(bodytext);
            List<JSONObject> attachments=new ArrayList<>();GmailApi.attachments(m.optJSONObject("payload"),attachments);for(JSONObject a:attachments){String name=a.optString("filename","Attachment");section.addView(button("Save "+name,()->saveAttachment(m.optString("id"),a)));}content.addView(section);line(content);}
        return s;
    }
    void threadActions(JSONObject t){
        if(loading||previewVisible||!opened.equals(t.optString("id"))||threadMore==null)return;
        boolean starred=GmailApi.label(t,"STARRED");boolean trash=label.equals("TRASH");
        LinearLayout options=col();options.setPadding(dp(6),dp(6),dp(6),dp(6));options.setBackground(rounded(Color.WHITE,14));
        PopupWindow popup=new PopupWindow(options,Math.min(dp(260),getResources().getDisplayMetrics().widthPixels-dp(24)),-2,true);
        popup.setBackgroundDrawable(rounded(Color.WHITE,14));popup.setElevation(dp(8));popup.setOutsideTouchable(true);
        options.addView(menuRow(R.drawable.ic_star,starred?"Remove star":"Star",false,()->{popup.dismiss();mutate(t,starred?"":"STARRED",starred?"STARRED":"",false,false);}));
        options.addView(menuRow(R.drawable.ic_mail_stack,"Mark unread",false,()->{popup.dismiss();mutate(t,"UNREAD","",false,false);}));
        options.addView(menuRow(R.drawable.ic_archive,"Archive",false,()->{popup.dismiss();mutate(t,"","INBOX",false,false);}));
        options.addView(menuRow(trash?R.drawable.ic_restore:R.drawable.ic_trash,trash?"Restore":"Move to Trash",false,()->{popup.dismiss();mutate(t,"","",true,trash);}));
        options.addView(menuRow(R.drawable.ic_refresh,"Reload images",false,()->{popup.dismiss();open(t.optString("id"));}));
        popup.showAsDropDown(threadMore,0,dp(4),Gravity.END);
    }
    static List<String> threadIds(List<JSONObject> threads){
        List<String> ids=new ArrayList<>();for(JSONObject item:threads)ids.add(item.optString("id"));return ids;
    }
    void mutate(JSONObject t,String add,String remove,boolean trash,boolean restore){
        String id=t.optString("id");
        if(api==null||!id.equals(opened))return;
        if(isInbox()&&(trash&&!restore||remove.equals("INBOX"))&&rowById(id)!=null){if(shownId.equals(id)&&!mutationBusy&&!composeOpen)fastRemove(t,trash);return;}
        if(loading||mutationBusy)return;
        loading=true;mutationBusy=true;beginMutationFeedback(add,remove,trash,restore);GmailApi c=api;int gen=epoch;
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
                    loading=false;mutationBusy=false;
                    if(advance&&!successor.isEmpty()){open(successor,true);return;}
                    if(advance&&before.contains(id)&&(!next.isEmpty()||!pageKnown||wasLoading)){
                        advancePage(c,new HashSet<>(before),id,GmailApi.last(t).optLong("internalDate",0));return;
                    }
                    showInbox();if(advance)animateIn(inboxList,-8);
                }
                if(opened.isEmpty()&&(!advance||rows.isEmpty()||wasLoading))load(false);
            });
        }catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch&&api==c){loading=false;mutationBusy=false;endMutationFeedback();banner(problem(e));}});}});
    }
    void fastRemove(JSONObject t,boolean trash){
        String id=t.optString("id");GmailApi c=api;List<String> before=threadIds(rows);int index=before.indexOf(id);
        if(c==null||index<0||!shownId.equals(opened)||!shownId.equals(id)||fastRemovals.suppressed(id))return;
        if(fastRemovals.size()>=50){toast("Saving earlier changes; please wait a moment.");return;}
        JSONObject original=rows.get(index);String previous=index==0?"":before.get(index-1),successor=ConversationOrder.nextAfter(before,id);
        Removal removal=new Removal(original,previous,successor,index,trash);if(!fastRemovals.enqueue(id,removal))return;
        rows.remove(index);if(listLoading){listEpoch++;if(listTask!=null)listTask.cancel(true);listLoading=false;pageKnown=false;}
        // Queue only the exact inbox conversation the user tapped, in tap order.
        // Navigation is immediate; no Gmail request or animation is on this path.
        archiveIo.execute(()->{try{if(trash)c.trash(id,false);else c.modify(id,"","INBOX");runOnUiThread(()->finishFastRemoval(c,id,true,null));}
            catch(Exception error){runOnUiThread(()->finishFastRemoval(c,id,false,error));}});
        if(!successor.isEmpty()){open(successor,true);return;}
        if(!next.isEmpty()||!pageKnown){if(openTask!=null)openTask.cancel(true);showReaderLoading(null,"Saving change · Loading next conversation…");advancePage(c,new HashSet<>(before),id,GmailApi.last(t).optLong("internalDate",0));return;}
        if(openTask!=null)openTask.cancel(true);epoch++;loading=false;showInbox();
    }
    void finishFastRemoval(GmailApi c,String id,boolean success,Exception error){
        if(destroyed||api!=c)return;Removal entry=success?fastRemovals.succeed(id):fastRemovals.fail(id);if(entry==null)return;
        if(!success){
            reconcileRemovals=true;
            if(isInbox()&&rowById(id)==null)rows.add(FastRemovalQueue.restoreIndex(threadIds(rows),entry.previous,entry.next,entry.index),entry.row);
            String subject=GmailApi.head(GmailApi.last(entry.row),"Subject");toast((entry.trash?"Couldn't move to Trash: ":"Couldn't archive: ")+(subject.isEmpty()?"conversation":subject)+". Returned to inbox; refresh to check Gmail.");
        }else if(isInbox())rows.removeIf(x->id.equals(x.optString("id")));
        else if(entry.trash&&!label.equals("TRASH"))rows.removeIf(x->id.equals(x.optString("id")));
        renderRows();
        if(fastRemovals.size()==0){
            if(reconcileRemovals&&isInbox()){reconcileRemovals=false;load(false);}
            else{boolean inbox=isInbox();List<JSONObject> preview=inbox?new ArrayList<>(rows):Collections.emptyList();String account=email;listIo.execute(()->{synchronized(snapshot){if(!destroyed&&api==c){if(inbox)snapshot.save(account,preview);else snapshot.clear();}}});}
        }
        if(opened.isEmpty()){renderRows();maybeRefreshReturningInbox();}
        else if(!mutationBusy&&!loading)banner(fastRemovals.size()>0?"Saving "+fastRemovals.size()+" change(s)…":"");
    }
    void advancePage(GmailApi c,Set<String> seen,String processed,long anchorMillis){
        // At a page boundary, keep the reader visible and retrieve the following page only.
        int gen=++epoch,listGen=++listEpoch;String l=label,q=query,p=next;if(isInbox())seen.addAll(fastRemovals.suppressedIds());
        if(listTask!=null)listTask.cancel(true);listLoading=true;listError="";loading=true;selected=null;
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
                listLoading=false;listError="";
                // The prior mutation is confirmed; don't bring its row back from a stale page.
                incoming.removeIf(x->processed.equals(x.optString("id")));
                mergePage(incoming,true);next=following;pageKnown=true;
                if(gen==epoch){if(!chosen.isEmpty()&&!fastRemovals.suppressed(chosen))open(chosen,true);else{loading=false;showInbox();animateIn(inboxList,-8);}}
                else if(opened.isEmpty()){renderRows();maybeRefreshReturningInbox();}
            });
        }catch(Exception e){runOnUiThread(()->{if(destroyed||api!=c||listGen!=listEpoch)return;listLoading=false;listError=problem(e);
            if(gen==epoch){loading=false;showInbox();}
            else if(opened.isEmpty()){renderRows();maybeRefreshReturningInbox();}
        });}});
    }
    void saveAttachment(String id,JSONObject p){if(loading)return;saveMsg=id;savePart=p;String mime=p.optString("mimeType","application/octet-stream");Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,p.optString("filename","attachment"));try{startActivityForResult(i,SAVE);}catch(Exception e){toast("No file picker available");}}
    EditText composeField(String hint,String value,boolean multi,boolean address){
        EditText e=new EditText(this);e.setTextSize(16);e.setTextColor(FG);e.setHintTextColor(MUTED);e.setHint(hint);e.setText(value);e.setBackground(null);e.setPadding(0,dp(10),0,dp(10));e.setGravity(Gravity.TOP|Gravity.START);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|(multi?android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES:address?android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES));
        if(multi){e.setMinHeight(dp(180));e.setHorizontallyScrolling(false);e.setImeOptions(EditorInfo.IME_FLAG_NO_ENTER_ACTION);}else{e.setSingleLine(true);e.setMinHeight(dp(48));e.setImeOptions(EditorInfo.IME_ACTION_NEXT);}
        return e;
    }
    LinearLayout composeRow(LinearLayout parent,String caption,EditText field){
        LinearLayout r=row();r.setPadding(dp(18),0,dp(18),0);
        TextView name=text(caption,14,MUTED,false);name.setLabelFor(field.getId());r.addView(name,new LinearLayout.LayoutParams(dp(64),-2));r.addView(field,new LinearLayout.LayoutParams(0,-2,1));parent.addView(r);return r;
    }
    void compose(JSONObject thread){
        if(api==null||composeOpen||loading||(thread!=null&&previewVisible))return;composeOpen=true;JSONObject m=thread==null?null:GmailApi.last(thread);String to="",sub="",mid="",refs="",threadId="";
        if(m!=null){String sender=GmailApi.head(m,"Reply-To");if(sender.isEmpty())sender=GmailApi.head(m,"From");try{to=MailMime.address(sender);if(to.equalsIgnoreCase(email))to=MailMime.recipients(GmailApi.head(m,"To"));}catch(IllegalArgumentException ignored){to="";}sub=GmailApi.head(m,"Subject");if(!sub.toLowerCase(Locale.ROOT).startsWith("re:"))sub="Re: "+sub;mid=GmailApi.head(m,"Message-ID");refs=GmailApi.head(m,"References");threadId=thread.optString("id");}
        final String initialTo=to,initialSubject=sub,messageId=mid,reference=(refs+" "+mid).trim(),tid=threadId;
        final boolean[] sending={false};final Runnable[] closeAction={null};
        Dialog dialog=new Dialog(this,R.style.ComposeTheme){@Override public void onBackPressed(){if(!sending[0]&&closeAction[0]!=null)closeAction[0].run();}};
        composeDialog=dialog;dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout page=col();page.setBackgroundColor(BG);page.setFocusableInTouchMode(true);
        LinearLayout bar=row();pad(bar,8,4);ImageButton close=icon(R.drawable.ic_x,"Close message",()->{if(closeAction[0]!=null)closeAction[0].run();});bar.addView(close,new LinearLayout.LayoutParams(dp(48),dp(48)));
        TextView title=text(thread==null?"New message":"Reply",22,FG,true);title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);weighted(bar,title);
        Button send=new Button(this);send.setText("Send");send.setTextSize(15);send.setTextColor(Color.WHITE);send.setTypeface(Typeface.DEFAULT,Typeface.BOLD);send.setAllCaps(false);send.setMinWidth(0);send.setMinimumWidth(0);send.setMinHeight(0);send.setMinimumHeight(0);send.setGravity(Gravity.CENTER);send.setPadding(dp(18),0,dp(18),0);send.setContentDescription("Send message");send.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),rounded(FG,22),rounded(Color.WHITE,22)));bar.addView(send,new LinearLayout.LayoutParams(-2,dp(44)));send.setFocusable(true);page.addView(bar);line(page);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout form=col();form.setPadding(0,dp(4),0,0);scroll.addView(form);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        EditText recipient=composeField("Email address",to,false,true),cc=composeField("Cc","",false,true),bcc=composeField("Bcc","",false,true),subject=composeField("Subject",sub,false,false),message=composeField("Write your message…","",true,false);
        for(EditText e:new EditText[]{recipient,cc,bcc,subject,message})e.setId(View.generateViewId());
        LinearLayout toRow=composeRow(form,"To",recipient);TextView reveal=text("Cc/Bcc",12,MUTED,true);reveal.setGravity(Gravity.CENTER);reveal.setPadding(dp(8),0,dp(2),0);reveal.setMinHeight(dp(48));reveal.setContentDescription("Show Cc and Bcc");reveal.setFocusable(true);toRow.addView(reveal);line(form);
        LinearLayout extra=col();composeRow(extra,"Cc",cc);line(extra);composeRow(extra,"Bcc",bcc);line(extra);extra.setVisibility(View.GONE);form.addView(extra);
        reveal.setOnClickListener(v->{extra.setVisibility(View.VISIBLE);reveal.setVisibility(View.GONE);});
        composeRow(form,"Subject",subject);line(form);
        message.setPadding(dp(18),dp(16),dp(18),dp(18));form.addView(message,new LinearLayout.LayoutParams(-1,0,1));
        TextView notice=text("",13,MUTED,false);notice.setPadding(dp(18),dp(8),dp(18),dp(12));notice.setVisibility(View.GONE);notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);page.addView(notice);
        Runnable discard=()->{hideKeyboard(page);dialog.dismiss();};
        closeAction[0]=()->{if(sending[0])return;if(!initialTo.equals(recipient.getText().toString())||!initialSubject.equals(subject.getText().toString())||cc.length()>0||bcc.length()>0||message.length()>0)new AlertDialog.Builder(this).setTitle("Discard message?").setMessage("Your unsent changes will be lost.").setPositiveButton("Discard",(d,w)->discard.run()).setNegativeButton("Keep writing",null).show();else discard.run();};
        dialog.setContentView(page);dialog.setCanceledOnTouchOutside(false);dialog.setOnDismissListener(x->{composeOpen=false;composeDialog=null;handler.post(this::maybeRefreshReturningInbox);});
        send.setOnClickListener(v->{
            if(sending[0])return;String raw;
            try{raw=MailMime.message(email,recipient.getText().toString(),cc.getText().toString(),bcc.getText().toString(),subject.getText().toString(),message.getText().toString(),messageId,reference);}catch(IllegalArgumentException e){notice.setText(e.getMessage());notice.setVisibility(View.VISIBLE);return;}
            GmailApi client=api;if(client==null){notice.setText("Reconnect Gmail first");notice.setVisibility(View.VISIBLE);return;}
            sending[0]=true;hideKeyboard(page);send.setEnabled(false);send.setAlpha(.5f);close.setEnabled(false);dialog.setCancelable(false);for(EditText e:new EditText[]{recipient,cc,bcc,subject,message})e.setEnabled(false);reveal.setEnabled(false);notice.setText("Sending…");notice.setVisibility(View.VISIBLE);
            io.execute(()->{try{client.send(raw,tid);runOnUiThread(()->{if(destroyed)return;dialog.dismiss();toast("Sent");if(opened.isEmpty())load(false);else open(opened);});}catch(Exception e){runOnUiThread(()->{if(destroyed)return;sending[0]=false;notice.setText(problem(e)+" If unsure, check Sent before retrying.");send.setEnabled(true);send.setAlpha(1f);close.setEnabled(true);dialog.setCancelable(true);for(EditText input:new EditText[]{recipient,cc,bcc,subject,message})input.setEnabled(true);reveal.setEnabled(true);});}});
        });
        dialog.show();Window w=dialog.getWindow();if(w!=null){w.setLayout(-1,-1);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            if(Build.VERSION.SDK_INT>=35){w.setDecorFitsSystemWindows(false);page.setOnApplyWindowInsetsListener((view,insets)->{android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());view.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;});page.requestApplyInsets();}
        }
        page.requestFocus();
    }
    void back(){if(!opened.isEmpty()){epoch++;if(openTask!=null)openTask.cancel(true);loading=false;mutationBusy=false;showInbox();animateIn(inboxList,-8);if((rows.isEmpty()||!pageKnown)&&!listLoading)load(false);}else super.onBackPressed();}
    @Override public void onBackPressed(){back();}
    @Override protected void onDestroy(){destroyed=true;if(composeDialog!=null)composeDialog.dismiss();handler.removeCallbacksAndMessages(null);disposeMailWeb();for(WebView web:new ArrayList<>(deferredWebs))destroyDeferred(web);if(listTask!=null)listTask.cancel(true);if(openTask!=null)openTask.cancel(true);listIo.shutdownNow();reader.shutdownNow();prefetchIo.shutdownNow();archiveIo.shutdown();io.shutdownNow();super.onDestroy();}
}
