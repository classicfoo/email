package com.classicfoo.email;
/** Keeps verified emptiness distinct from loading, missing network and pending writes. */
final class InboxPresentation {
    final String title,detail,banner; final boolean showIcon;
    private InboxPresentation(String title,String detail,String banner,boolean showIcon) {
        this.title=title;this.detail=detail;this.banner=banner;this.showIcon=showIcon;
    }
    static InboxPresentation resolve(String query,String label,boolean loading,boolean known,String error,int pending,boolean hasRows){
        String saving=pending>0?"Saving "+pending+" change"+(pending==1?"":"s")+"…":"";
        if(hasRows) return new InboxPresentation("","",error.isEmpty()?saving:error,true);
        if(loading) return new InboxPresentation("Checking mail…","",saving,false);
        if(!error.isEmpty()) return new InboxPresentation("Couldn't load mail",error+" Pull down to retry.","",true);
        if(pending>0) return new InboxPresentation("Saving changes…","","",false);
        if(!known) return new InboxPresentation("Checking mail","Pull down to refresh.","",false);
        if(!query.isEmpty()) return new InboxPresentation("No matching messages","Try a different search.","",true);
        if("INBOX".equals(label)) return new InboxPresentation("You're all caught up","No messages in your inbox.","",true);
        return new InboxPresentation("No messages","Nothing in this folder yet.","",true);
    }
}
