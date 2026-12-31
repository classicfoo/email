package com.classicfoo.email;

import java.util.Base64;
import java.nio.charset.StandardCharsets;

/** Produce a browser test from the exact renderer, not a separately written approximation. */
public final class MobileMailFixture {
    public static void main(String[] args){
        String sample="<html><head><style>.outer{width:680px!important;min-width:680px!important}.column{width:260px!important}@media(max-width:480px){.mobile{font-size:15px}}</style></head><body style='min-width:680px!important;background:#fff'>"
            +"<table width='680' style='width:680px!important;min-width:680px!important' cellpadding='12' bgcolor='#ffffff'><tr><td width='656' style='width:656px!important'><div class='outer' style='width:620px!important; min-width:620px!important'><table width='600' style='width:600px!important;min-width:600px'><tr><td style='width:575px!important' align='center'><h2 class='mobile'>Thanks for booking with Example Clinic</h2><p>Your appointment confirmation has a long line that should wrap normally rather than being clipped on narrow screens.</p><table width='500'><tr><td class='column' width='250'><b>Appointment information</b></td><td class='column' width='250'>Monday January 4 at 10:30 AM</td></tr></table><p>https://example.test/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa</p></td></tr></table></div></td></tr></table></body></html>";
        String fragment=HtmlMail.render(sample,"mail-msg-0",x->"");
        String html="<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>"+HtmlMail.PAGE_CSS+"</style></head><body><h1 class='mail-subject'>Appointment confirmed</h1>"+fragment+"</body></html>";
        String encoded=Base64.getEncoder().encodeToString(html.getBytes(StandardCharsets.UTF_8));
        System.out.println("<!doctype html><html><head><meta charset='utf-8'></head><body data-result='pending'><pre id='result'></pre><script>const html=new TextDecoder().decode(Uint8Array.from(atob('"+encoded+"'),c=>c.charCodeAt(0))); const sizes=[320,360,412]; const result=[]; for(const width of sizes){const frame=document.createElement('iframe');frame.width=width;frame.height=720;frame.style.border='0';frame.onload=()=>{const d=frame.contentDocument;const content=d.querySelector('.mail-content');const bounds=content.getBoundingClientRect();const maxRight=Math.max(...[...content.querySelectorAll('table,td,div,p,h2')].map(x=>x.getBoundingClientRect().right));const pass=content.scrollWidth<=content.clientWidth+2 && maxRight<=bounds.right+2&&d.documentElement.scrollWidth<=width+2;result.push({width,pass,scrollWidth:content.scrollWidth,clientWidth:content.clientWidth,maxRight});if(result.length===sizes.length){document.body.dataset.result=result.every(x=>x.pass)?'pass':'fail';document.getElementById('result').textContent=JSON.stringify(result);}}; frame.srcdoc=html;document.body.append(frame);}</script></body></html>");
    }
}
