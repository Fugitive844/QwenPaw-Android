package cn.qwenpaw.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import okhttp3.mockwebserver.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Supplier;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

/** Two independent fake QwenPaw instances; every request must carry a token issued by the instance it reaches. */
@RunWith(AndroidJUnit4.class)
public class MultiAccountUiTest {
    private static final class Instance {
        final MockWebServer server=new MockWebServer();final String user,password,label;
        final Set<String> valid=ConcurrentHashMap.newKeySet();final AtomicInteger logins=new AtomicInteger(),rejected=new AtomicInteger();
        Instance(String user,String password,String label)throws IOException{
            this.user=user;this.password=password;this.label=label;
            server.setDispatcher(new Dispatcher(){@Override public MockResponse dispatch(RecordedRequest request){
                String path=request.getPath();
                if(path.equals("/api/auth/status"))return json(Json.obj("enabled",true,"mode","standalone","has_users",true));
                if(path.equals("/api/auth/login")){
                    JSONObject body=Json.object(Json.parse(request.getBody().readUtf8()));
                    if(!user.equals(body.optString("username")) || !password.equals(body.optString("password")))return json(Json.obj("detail","Invalid credentials")).setResponseCode(401);
                    String token=label+"-token-"+logins.incrementAndGet();valid.add(token);return json(Json.obj("token",token,"username",user));
                }
                String auth=request.getHeader("Authorization");
                if(auth==null || !valid.contains(auth.replaceFirst("^Bearer ",""))){rejected.incrementAndGet();return json(Json.obj("detail","Not authenticated")).setResponseCode(401);}
                if(path.equals("/api/agents"))return json(Json.obj("agents",Json.arr(Json.obj("id","default","name",label+" 工作区","enabled",true))));
                if(path.startsWith("/api/chats?"))return json(Json.arr(chat()));
                if(path.equals("/api/chats/"+label+"-chat"))return json(Json.obj("messages",new JSONArray(),"status","idle"));
                if(path.startsWith("/api/chats/thinking-default") || path.endsWith("/thinking"))return json(Json.obj("model","m","model_name","模型"));
                if(path.equals("/api/models") || path.equals("/api/loops") || path.equals("/api/skills"))return json(new JSONArray());
                if(path.startsWith("/api/loops/status"))return json(Json.obj("state","idle"));
                if(path.startsWith("/api/approval/list"))return json(Json.obj("pending_approvals",new JSONArray()));
                return json(new JSONObject());
            }});
            server.start();
        }
        JSONObject chat(){return Json.obj("id",label+"-chat","name",label+" 的对话","session_id","s-"+label,"user_id",user,"channel","console","status","idle","updated_at","2026-10-08");}
        String base(){return "http://127.0.0.1:"+server.getPort();}
        String port(){return Integer.toString(server.getPort());}
    }
    private static MockResponse json(Object o){return new MockResponse().setHeader("Content-Type","application/json").setBody(o.toString());}
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private ChatController c;
    private Instance alpha,beta;
    private ActivityScenario<MainActivity> scenario;

    @Before public void setup()throws Exception{
        alpha=new Instance("alice","pw-a","alpha");beta=new Instance("bob","pw-b","beta");
        PawApplication app=(PawApplication)context.getApplicationContext();c=get(app::ensureChat);reset();
    }
    @After public void teardown()throws Exception{
        if(scenario!=null)scenario.close();reset();alpha.server.shutdown();beta.server.shutdown();
    }
    private void reset(){main(()->{c.cancelLogin();for(String id:ids())c.removeAccount(id);c.logout();});}
    private List<String> ids(){List<String> result=new ArrayList<>();for(int i=0;i<c.accounts.length();i++)result.add(Json.str(c.accounts.optJSONObject(i),"id"));return result;}
    private void main(Runnable r){InstrumentationRegistry.getInstrumentation().runOnMainSync(r);}
    private <T> T get(Supplier<T> value){AtomicReference<T> result=new AtomicReference<>();main(()->result.set(value.get()));return result.get();}
    private void waitFor(java.util.function.BooleanSupplier ready)throws Exception{
        long end=System.currentTimeMillis()+15000;while(System.currentTimeMillis()<end){if(get(ready::getAsBoolean))return;Thread.sleep(40);}
        throw new AssertionError("Timed out waiting for application state: "+get(()->c.status+" / "+c.loginStatus));
    }
    /** Main thread only. */
    private JSONObject find(Instance s){return Accounts.match(c.accounts,s.base(),s.user);}
    private void signIn(Instance s,String name,boolean remember)throws Exception{
        int before=get(()->c.signIns);main(()->c.login("",name,s.base(),s.user,s.password,"",remember));
        waitFor(()->c.signIns>before && c.loggedIn && c.agents.length()>0 && c.username.equals(s.user));
    }
    private void fillLogin(Instance s,String password,String name,boolean remember){
        onView(withHint("IP 或域名")).perform(scrollTo(),replaceText("127.0.0.1"));
        onView(withHint("用户名")).perform(scrollTo(),replaceText(s.user));
        onView(withHint("密码")).perform(scrollTo(),replaceText(password),closeSoftKeyboard());
        if(remember)onView(withText("记住密码，登录过期后自动重新登录")).perform(scrollTo(),click());
        onView(withHint("例如：公司、家里、测试环境")).perform(scrollTo(),replaceText(name),closeSoftKeyboard());
        onView(withText("高级连接选项")).perform(scrollTo(),click());
        onView(withHint("端口（留空使用默认值）")).perform(scrollTo(),replaceText(s.port()),closeSoftKeyboard());
        onView(isAssignableFrom(android.widget.Spinner.class)).perform(scrollTo(),click());onData(allOf(is(instanceOf(String.class)),is("http"))).perform(click());
        onView(withText("连接服务器")).perform(scrollTo(),click());
    }
    private void openAccounts(){onView(withContentDescription(containsString("切换账户"))).perform(click());onView(withContentDescription("账户列表")).check(matches(isDisplayed()));}
    private void screenshot(String name)throws Exception{
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();Thread.sleep(450);
        Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        File dir=context.getExternalFilesDir("evidence");dir.mkdirs();
        try(OutputStream out=new FileOutputStream(new File(dir,name+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();
    }

    @Test public void accountsKeepSeparateServersTokensAndConversations()throws Exception{
        scenario=ActivityScenario.launch(MainActivity.class);
        fillLogin(alpha,"pw-a","公司",false);
        waitFor(()->c.loggedIn && c.agents.length()>0 && c.chats.length()==1);
        onView(withText("公司")).check(matches(isDisplayed()));
        main(()->c.open(c.chats.optJSONObject(0)));waitFor(()->c.chat!=null && !c.busy);
        onView(withHint("发送消息…")).perform(click(),replaceText("A 的草稿"),closeSoftKeyboard());

        openAccounts();screenshot("multi-account-panel-single");onView(withText("添加账户")).perform(click());
        onView(withText("添加新账户，已保存的账户不受影响。")).check(matches(isDisplayed()));screenshot("multi-account-add");
        fillLogin(beta,"wrong","家里",false);
        waitFor(()->!c.signingIn && c.loginStatus.equals("用户名、密码或访问令牌不正确"));
        onView(withText("用户名、密码或访问令牌不正确")).check(matches(isDisplayed()));
        assertTrue(get(()->c.loggedIn));assertEquals("alice",get(()->c.username));assertEquals("alpha-token-1",get(()->c.token));assertEquals(1,(int)get(()->c.accounts.length()));
        onView(withHint("密码")).perform(scrollTo(),replaceText("pw-b"),closeSoftKeyboard());onView(withText("连接服务器")).perform(scrollTo(),click());
        waitFor(()->c.username.equals("bob") && c.agents.length()>0 && c.chats.length()==1);

        assertEquals(beta.base(),get(()->c.base));assertEquals("beta-token-1",get(()->c.token));assertNull(get(()->c.chat));
        assertEquals("beta-chat",get(()->Json.str(c.chats.optJSONObject(0),"id")));
        onView(withText("家里")).check(matches(isDisplayed()));onView(withHint("发送消息…")).check(matches(withText("")));
        assertEquals(2,(int)get(()->c.accounts.length()));assertTrue(get(()->c.signedIn(find(alpha))));

        openAccounts();screenshot("multi-account-panel");
        onData(anything()).inAdapterView(withContentDescription("账户列表")).atPosition(0).perform(click());
        waitFor(()->c.username.equals("alice") && c.chat!=null && c.chat.optString("id").equals("alpha-chat") && !c.busy);
        assertEquals(alpha.base(),get(()->c.base));assertEquals("alpha-token-1",get(()->c.token));
        onView(withHint("发送消息…")).check(matches(withText("A 的草稿")));onView(withText("公司")).check(matches(isDisplayed()));screenshot("multi-account-restored");
        assertEquals(1,alpha.logins.get());assertEquals(1,beta.logins.get());
        assertEquals(0,alpha.rejected.get());assertEquals(0,beta.rejected.get());
    }

    @Test public void rememberedPasswordRenewsAnExpiredToken()throws Exception{
        scenario=ActivityScenario.launch(MainActivity.class);
        signIn(alpha,"",true);assertTrue(get(()->find(alpha).optBoolean("remember")));
        alpha.valid.clear();main(()->c.refreshChats(false));
        waitFor(()->c.loggedIn && c.token.equals("alpha-token-2") && c.agents.length()>0);
        assertEquals(2,alpha.logins.get());
        // Signing out also forgets the remembered password.
        main(c::logout);assertFalse(get(()->find(alpha).optBoolean("remember")));
    }

    @Test public void expiryWithoutRememberedPasswordReturnsToThatAccountsSignIn()throws Exception{
        signIn(alpha,"公司",false);signIn(beta,"",false);
        scenario=ActivityScenario.launch(MainActivity.class);waitFor(()->c.chats.length()==1);
        beta.valid.clear();main(()->c.refreshChats(false));waitFor(()->!c.loggedIn);
        onView(withText("连接服务器")).check(matches(isDisplayed()));
        onView(withHint("用户名")).check(matches(withText("bob")));onView(withHint("IP 或域名")).check(matches(withText("127.0.0.1")));
        assertEquals(1,beta.logins.get());assertTrue(get(()->c.signedIn(find(alpha))));assertFalse(get(()->c.signedIn(find(beta))));
        screenshot("multi-account-expired");
        onView(withText("切换或添加账户（2）")).perform(scrollTo(),click());
        onData(anything()).inAdapterView(withContentDescription("账户列表")).atPosition(0).perform(click());
        waitFor(()->c.loggedIn && c.username.equals("alice") && c.agents.length()>0);onView(withText("公司")).check(matches(isDisplayed()));
    }

    @Test public void removedAccountsForgetSecretsAndSavedAccountsSurviveRestart()throws Exception{
        signIn(alpha,"",true);signIn(beta,"",false);
        String alphaId=get(()->Json.str(find(alpha),"id")),betaId=get(()->Json.str(find(beta),"id"));
        main(()->{c.draft="B 草稿";c.saveDraft();});
        ChatController restarted=get(()->new ChatController(context));
        assertEquals(2,restarted.accounts.length());assertEquals(betaId,restarted.accountId);assertEquals("beta-token-1",restarted.token);assertTrue(restarted.loggedIn);assertEquals("B 草稿",restarted.draft);
        main(()->c.removeAccount(betaId));
        assertEquals(alphaId,get(()->c.accountId));assertEquals("alpha-token-1",get(()->c.token));
        SharedPreferences prefs=context.getSharedPreferences("connection",0),vault=context.getSharedPreferences("vault",0);
        for(String key:prefs.getAll().keySet())assertFalse(key,key.startsWith(Accounts.settingPrefix(betaId)));
        for(String key:vault.getAll().keySet())assertFalse(key,key.contains(betaId));
        assertTrue(vault.contains("password:"+alphaId));
        main(()->c.removeAccount(alphaId));assertFalse(vault.contains("password:"+alphaId));assertFalse(get(()->c.loggedIn));assertEquals("",get(()->c.accountId));
    }

    @Test public void singleAccountInstallMigratesIntoFirstAccount()throws Exception{
        TokenVault tokens=new TokenVault(context);tokens.saveToken("legacy-tmp","legacy-token");
        SharedPreferences vault=context.getSharedPreferences("vault",0),prefs=context.getSharedPreferences("connection",0);
        assertTrue(vault.edit().putString("token",vault.getString("token:legacy-tmp","")).putString("iv",vault.getString("token:legacy-tmp.iv","")).remove("token:legacy-tmp").remove("token:legacy-tmp.iv").commit());
        String legacy=alpha.base()+"|alice|";
        assertTrue(prefs.edit().clear().putString("base",alpha.base()).putString("username","alice").putString("agent","default").putString("lastChat","alpha-chat").putString(legacy+"default|draft|draft","旧草稿").putString(legacy+"default|alpha-chat|level","STRICT").commit());
        ChatController migrated=get(()->new ChatController(context));
        try{
            assertEquals(1,migrated.accounts.length());assertTrue(migrated.loggedIn);assertEquals("legacy-token",migrated.token);
            assertEquals(alpha.base(),migrated.base);assertEquals("alice",migrated.username);assertEquals("旧草稿",migrated.draft);
            assertEquals("alpha-chat",Json.str(migrated.accounts.optJSONObject(0),"lastChat"));
            String prefix=Accounts.settingPrefix(migrated.accountId);
            assertEquals("STRICT",prefs.getString(prefix+"default|alpha-chat|level",""));
            for(String key:List.of("base","username","agent","lastChat",legacy+"default|draft|draft"))assertFalse(key,prefs.contains(key));
            assertFalse(vault.contains("token"));assertFalse(vault.contains("iv"));
        }finally{main(()->migrated.removeAccount(migrated.accountId));}
    }
}
