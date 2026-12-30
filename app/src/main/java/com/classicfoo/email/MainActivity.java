package com.classicfoo.email;

import android.app.*;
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
    final List<JSONObject> rows=new ArrayList<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    LinearLayout root,body,head; TextView status; ScrollView scroll; EditText search;
    GmailApi api; String email="",label="INBOX",query="",next="",opened="";
    boolean loading,authenticating,destroyed,composeOpen; int epoch,scrollY;
    JSONObject selected; String saveMsg; JSONObject savePart;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(String v,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(v);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    LinearLayout col(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);return c;}
    LinearLayout row(){LinearLayout c=new LinearLayout(this);c.setGravity(Gravity.CENTER_VERTICAL);return c;}
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    void line(LinearLayout p){View v=new View(this);v.setBackgroundColor(LINE);p.addView(v,new LinearLayout.LayoutParams(-1,dp(1)));}
    Button button(String label,Runnable run){Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setTextColor(FG);b.setOnClickListener(v->run.run());return b;}
    ImageButton icon(int res,String desc,Runnable run){ImageButton b=new ImageButton(this);b.setImageResource(res);b.setImageTintList(ColorStateList.valueOf(FG));b.setBackgroundColor(Color.TRANSPARENT);b.setContentDescription(desc);b.setOnClickListener(v->run.run());return b;}
    void addIcon(LinearLayout p,int res,String desc,Runnable r){p.addView(icon(res,desc,r),new LinearLayout.LayoutParams(dp(48),dp(48)));}
    void weighted(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void base(){root=col();root.setBackgroundColor(BG);if(Build.VERSION.SDK_INT>=35){root.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets s=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(s.left,s.top,s.right,s.bottom);return i;});}setContentView(root);root.requestApplyInsets();}
    void banner(String value){if(status!=null)status.setText(value);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String saved(){return getPreferences(MODE_PRIVATE).getString("account","");}
    @Override public void onCreate(Bundle b){super.onCreate(b);connectScreen("");if(!saved().isEmpty())authorize();}
    void connectScreen(String error){
        base();LinearLayout c=col();c.setGravity(Gravity.CENTER);pad(c,28,24);root.addView(c,new LinearLayout.LayoutParams(-1,-1));
        TextView title=text("Mail",34,FG,true);c.addView(title);
        TextView sub=text("A simple personal Gmail client",16,MUTED,false);pad(sub,0,10);c.addView(sub);
        TextView note=text("Sign in with your Google account. Your email is fetched directly from Gmail; this app has no external server.",15,MUTED,false);note.setGravity(Gravity.CENTER);pad(note,0,12);c.addView(note);
        status=text(error,14,MUTED,false);status.setGravity(Gravity.CENTER);c.addView(status);
        c.addView(button("Connect Gmail",this::authorize));if(!saved().isEmpty())c.addView(button("Choose another account",()->{getPreferences(MODE_PRIVATE).edit().remove("account").apply();authorize();}));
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
        final GmailApi client=new GmailApi(token);banner("Checking Gmail account…");
        io.execute(()->{try{String addr=client.profile();runOnUiThread(()->{if(destroyed)return;api=client;email=addr;getPreferences(MODE_PRIVATE).edit().putString("account",addr).apply();rows.clear();opened="";selected=null;showInbox();load(false);});}catch(Exception e){runOnUiThread(()->{if(!destroyed)banner(problem(e));});}});
    }
    String problem(Exception e){if(e instanceof GmailApi.ApiError){int c=((GmailApi.ApiError)e).code;if(c==401)return "Google session expired. Reconnect Gmail.";if(c==403)return "Gmail access denied. Check Google permission and API setup.";if(c==429)return "Too many requests. Try again shortly.";return "Gmail request failed ("+c+"). Try again.";}return "Couldn't reach Gmail. Check your connection and try again.";}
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
        LinearLayout controls=row();pad(controls,12,0);status=text("",12,MUTED,false);weighted(controls,status);controls.addView(button("Refresh",()->load(false)));root.addView(controls);line(root);
        scroll=new ScrollView(this);body=col();scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));renderRows();
    }
    void doSearch(){query=search.getText().toString().trim();label="";((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);scrollY=0;rows.clear();showInbox();load(false);}
    void folders(){
        String[] names={"Inbox","Starred","Sent","All mail","Trash","Reconnect Gmail","Disconnect and clear local session"};
        String[] ids={"INBOX","STARRED","SENT","","TRASH"};
        new AlertDialog.Builder(this).setTitle("Mail").setItems(names,(d,i)->{if(i<ids.length){label=ids[i];query="";scrollY=0;rows.clear();showInbox();load(false);}else if(i==5){api=null;rows.clear();epoch++;loading=false;connectScreen("");authorize();}else{new AlertDialog.Builder(this).setMessage("Disconnect Mail? Your Gmail messages will remain in Google.").setPositiveButton("Disconnect",(x,y)->{epoch++;api=null;rows.clear();selected=null;email="";loading=false;getPreferences(MODE_PRIVATE).edit().clear().apply();connectScreen("");}).setNegativeButton("Cancel",null).show();}}).show();
    }
    void renderRows(){
        if(body==null||!opened.isEmpty())return;body.removeAllViews();
        if(rows.isEmpty()&&!loading){TextView empty=text("No messages to display",15,MUTED,false);pad(empty,18,18);body.addView(empty);}
        for(JSONObject t:rows){JSONObject m=GmailApi.last(t);boolean unread=GmailApi.label(t,"UNREAD");LinearLayout cell=col();pad(cell,16,11);
            LinearLayout a=row();String from=GmailApi.head(m,"From");if(label.equals("SENT"))from=GmailApi.head(m,"To");int lt=from.indexOf('<');if(lt>0)from=from.substring(0,lt).trim().replaceAll("^\\\"|\\\"$","");TextView sender=text(from.isEmpty()?"Unknown sender":from,15,FG,unread);sender.setMaxLines(1);sender.setEllipsize(TextUtils.TruncateAt.END);weighted(a,sender);
            long millis=m.optLong("internalDate",0);String date="";if(millis>0){LocalDateTime local=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDateTime();date=local.toLocalDate().equals(LocalDate.now())?local.format(DateTimeFormatter.ofPattern("h:mm a")):local.format(DateTimeFormatter.ofPattern("d MMM"));}TextView stamp=text(date,12,MUTED,false);a.addView(stamp);cell.addView(a);
            String s=GmailApi.head(m,"Subject");TextView subject=text((GmailApi.label(t,"STARRED")?"★  ":"")+(s.isEmpty()?"(No subject)":s),15,FG,unread);subject.setMaxLines(1);subject.setEllipsize(TextUtils.TruncateAt.END);cell.addView(subject);
            TextView snip=text(GmailApi.plain(m.optString("snippet")),13,MUTED,false);snip.setMaxLines(2);snip.setEllipsize(TextUtils.TruncateAt.END);cell.addView(snip);body.addView(cell);line(body);cell.setOnClickListener(v->{scrollY=scroll.getScrollY();open(t.optString("id"));});
        }
        if(!next.isEmpty())body.addView(button("Load more",()->load(true)));
        if(scrollY>0)scroll.post(()->{if(opened.isEmpty())scroll.scrollTo(0,scrollY);});
    }
    void load(boolean append){
        if(api==null){connectScreen("Reconnect Gmail to continue.");return;}if(loading&&append)return;
        loading=true;int gen=++epoch;String l=label,q=query,p=append?next:"";GmailApi c=api;banner("Refreshing…");
        io.execute(()->{try{GmailApi.Page result=c.list(l,q,p);runOnUiThread(()->{if(destroyed||gen!=epoch)return;loading=false;if(!append)rows.clear();Set<String> existing=new HashSet<>();for(JSONObject t:rows)existing.add(t.optString("id"));for(JSONObject t:result.threads)if(existing.add(t.optString("id")))rows.add(t);next=result.next;banner(rows.size()+" loaded");renderRows();});}catch(Exception e){runOnUiThread(()->{if(destroyed||gen!=epoch)return;loading=false;banner(problem(e));if(!append&&rows.isEmpty())renderRows();});}});
    }
    void open(String id){
        if(api==null||id.isEmpty())return;int gen=++epoch;loading=false;opened=id;selected=null;base();LinearLayout bar=row();addIcon(bar,R.drawable.ic_back,"Back to inbox",this::back);weighted(bar,text("Conversation",19,FG,true));root.addView(bar);status=text("Loading conversation…",15,MUTED,false);pad(status,16,12);root.addView(status);GmailApi c=api;
        io.execute(()->{try{JSONObject t=c.thread(id,true);runOnUiThread(()->{if(destroyed||gen!=epoch)return;selected=t;showThread(t);});if(GmailApi.label(t,"UNREAD"))c.modify(id,"","UNREAD");}catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch)banner(problem(e));});}});
    }
    void showThread(JSONObject t){
        base();LinearLayout bar=row();addIcon(bar,R.drawable.ic_back,"Back to inbox",this::back);weighted(bar,text("Mail",20,FG,true));addIcon(bar,R.drawable.ic_more,"Conversation actions",()->threadActions(t));root.addView(bar);line(root);
        ScrollView s=new ScrollView(this);LinearLayout content=col();pad(content,16,12);s.addView(content);root.addView(s,new LinearLayout.LayoutParams(-1,0,1));
        JSONObject last=GmailApi.last(t);String subject=GmailApi.head(last,"Subject");content.addView(text(subject.isEmpty()?"(No subject)":subject,23,FG,true));JSONArray messages=GmailApi.messages(t);
        for(int i=0;i<messages.length();i++){JSONObject m=messages.optJSONObject(i);if(m==null)continue;LinearLayout section=col();pad(section,0,14);
            section.addView(text(GmailApi.head(m,"From"),15,FG,true));section.addView(text(GmailApi.head(m,"Date"),12,MUTED,false));TextView bodytext=text(GmailApi.body(m),16,FG,false);bodytext.setTextIsSelectable(true);pad(bodytext,0,12);section.addView(bodytext);
            List<JSONObject> attachments=new ArrayList<>();GmailApi.attachments(m.optJSONObject("payload"),attachments);for(JSONObject a:attachments){String name=a.optString("filename","Attachment");section.addView(button("Save "+name,()->saveAttachment(m.optString("id"),a)));}content.addView(section);line(content);}
        status=text("",12,MUTED,false);pad(status,16,0);root.addView(status);
        LinearLayout tools=row();pad(tools,8,4);tools.addView(button("Reply",()->compose(t)),new LinearLayout.LayoutParams(0,-2,1));tools.addView(button("Archive",()->mutate(t,"","INBOX",false,false)),new LinearLayout.LayoutParams(0,-2,1));tools.addView(button(label.equals("TRASH")?"Restore":"Trash",()->mutate(t,"","",true,label.equals("TRASH"))),new LinearLayout.LayoutParams(0,-2,1));root.addView(tools);
    }
    void threadActions(JSONObject t){boolean starred=GmailApi.label(t,"STARRED");String[] a={starred?"Remove star":"Star","Mark unread","Archive",label.equals("TRASH")?"Restore":"Move to Trash"};new AlertDialog.Builder(this).setItems(a,(d,i)->{if(i==0)mutate(t,starred?"":"STARRED",starred?"STARRED":"",false,false);if(i==1)mutate(t,"UNREAD","",false,false);if(i==2)mutate(t,"","INBOX",false,false);if(i==3)mutate(t,"","",true,label.equals("TRASH"));}).show();}
    void mutate(JSONObject t,String add,String remove,boolean trash,boolean restore){if(api==null||loading)return;loading=true;banner("Updating Gmail…");GmailApi c=api;String id=t.optString("id");int gen=epoch;io.execute(()->{try{if(trash)c.trash(id,restore);else c.modify(id,add,remove);runOnUiThread(()->{if(destroyed||gen!=epoch)return;loading=false;rows.removeIf(x->id.equals(x.optString("id")));showInbox();load(false);});}catch(Exception e){runOnUiThread(()->{if(!destroyed&&gen==epoch){loading=false;banner(problem(e));}});}});}
    void saveAttachment(String id,JSONObject p){saveMsg=id;savePart=p;String mime=p.optString("mimeType","application/octet-stream");Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,p.optString("filename","attachment"));try{startActivityForResult(i,SAVE);}catch(Exception e){toast("No file picker available");}}
    EditText field(LinearLayout c,String hint,String value,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setText(value);e.setTextSize(16);e.setSingleLine(!multi);e.setInputType(multi?android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE:android.text.InputType.TYPE_CLASS_TEXT);if(multi){e.setMinLines(5);e.setGravity(Gravity.TOP);}c.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
    void compose(JSONObject thread){
        if(api==null||composeOpen)return;composeOpen=true;JSONObject m=thread==null?null:GmailApi.last(thread);String to="",sub="",mid="",refs="",threadId="";
        if(m!=null){String sender=GmailApi.head(m,"Reply-To");if(sender.isEmpty())sender=GmailApi.head(m,"From");try{to=MailMime.address(sender);if(to.equalsIgnoreCase(email))to=MailMime.recipients(GmailApi.head(m,"To"));}catch(IllegalArgumentException ignored){to="";}sub=GmailApi.head(m,"Subject");if(!sub.toLowerCase(Locale.ROOT).startsWith("re:"))sub="Re: "+sub;mid=GmailApi.head(m,"Message-ID");refs=GmailApi.head(m,"References");threadId=thread.optString("id");}
        final String messageId=mid,reference=(refs+" "+mid).trim(),tid=threadId;LinearLayout c=col();pad(c,18,6);ScrollView sv=new ScrollView(this);sv.addView(c);
        EditText recipient=field(c,"To (comma-separated)",to,false),cc=field(c,"Cc", "",false),bcc=field(c,"Bcc","",false),subject=field(c,"Subject",sub,false),message=field(c,"Message","",true);
        TextView notice=text("",13,MUTED,false);c.addView(notice);AlertDialog dialog=new AlertDialog.Builder(this).setTitle(thread==null?"New message":"Reply").setView(sv).setPositiveButton("Send",null).setNegativeButton("Cancel",null).create();
        dialog.setOnDismissListener(x->composeOpen=false);
        dialog.setOnShowListener(x->{Button send=dialog.getButton(AlertDialog.BUTTON_POSITIVE);send.setOnClickListener(v->{String raw;try{raw=MailMime.message(email,recipient.getText().toString(),cc.getText().toString(),bcc.getText().toString(),subject.getText().toString(),message.getText().toString(),messageId,reference);}catch(IllegalArgumentException e){notice.setText(e.getMessage());return;}GmailApi client=api;if(client==null){notice.setText("Reconnect Gmail first");return;}send.setEnabled(false);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);dialog.setCancelable(false);notice.setText("Sending…");io.execute(()->{try{client.send(raw,tid);runOnUiThread(()->{if(destroyed)return;dialog.dismiss();toast("Sent");if(opened.isEmpty())load(false);else open(opened);});}catch(Exception e){runOnUiThread(()->{if(destroyed)return;notice.setText(problem(e)+" If unsure, check Sent before retrying.");send.setEnabled(true);dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);dialog.setCancelable(true);});}});});});dialog.show();
    }
    void back(){if(!opened.isEmpty()){epoch++;loading=false;showInbox();load(false);}else super.onBackPressed();}
    @Override public void onBackPressed(){back();}
    @Override protected void onDestroy(){destroyed=true;io.shutdownNow();super.onDestroy();}
}
