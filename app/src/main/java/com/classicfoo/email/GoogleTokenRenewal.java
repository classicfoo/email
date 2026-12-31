package com.classicfoo.email;

import android.accounts.Account;
import android.content.Context;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/** Never launches consent UI from a background network operation. */
final class GoogleTokenRenewal implements TokenRecovery.Renew {
    private final Context context;
    private final String email,scope;
    GoogleTokenRenewal(Context context,String email,String scope) {
        this.context=context.getApplicationContext(); this.email=email;this.scope=scope;
    }
    @Override public String fresh(String rejected) throws Exception {
        AuthorizationClient auth=Identity.getAuthorizationClient(context);
        Tasks.await(auth.clearToken(ClearTokenRequest.builder().setToken(rejected).build()),12,TimeUnit.SECONDS);
        AuthorizationResult r=Tasks.await(auth.authorize(AuthorizationRequest.builder()
                .setAccount(new Account(email,"com.google"))
                .setRequestedScopes(Collections.singletonList(new Scope(scope))).build()),20,TimeUnit.SECONDS);
        if(r.hasResolution() || !r.getGrantedScopes().contains(scope))return null;
        String token=r.getAccessToken();
        if(token==null||token.isEmpty()||token.equals(rejected))return null;
        // Do not send requests or expose cached mail under a different Google account.
        if(!email.equalsIgnoreCase(new GmailApi(token).profile()))return null;
        return token;
    }
}
