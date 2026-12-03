package org.telegram.ui;

import android.app.*;
import android.content.*;
import android.os.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import android.util.Base64;
import org.telegram.messenger.*;
import org.telegram.tgnet.*;
import org.telegram.ui.Components.BackupImageView;
import java.security.*;
import java.util.*;

public class FamilyActivity extends Activity {
    private final int account = UserConfig.selectedAccount;
    private SharedPreferences prefs;
    private LinearLayout page;
    private int generation;
    private boolean parent;
    private long chat;
    private final Handler timer = new Handler(Looper.getMainLooper());
    public static boolean allowed(int account, String kind, long id) {
        long owner = UserConfig.getInstance(account).getClientUserId();
        return owner != 0 && ApplicationLoader.applicationContext.getSharedPreferences("family_" + owner, 0).contains(kind + id);
    }
    private MessagesController controller() { return MessagesController.getInstance(account); }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ApplicationLoader.postInitApplication();
        prefs = getSharedPreferences("family_" + UserConfig.getInstance(account).getClientUserId(), 0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    @Override protected void onResume() {
        super.onResume();
        ConnectionsManager.getInstance(account).setAppPaused(false, false);
        home();
    }
    @Override protected void onPause() {
        parent = false;
        generation++;
        timer.removeCallbacksAndMessages(null);
        setContentView(new View(this));
        ConnectionsManager.getInstance(account).setAppPaused(true, false);
        super.onPause();
    }
    private void screen(String title) {
        generation++;
        timer.removeCallbacksAndMessages(null);
        setTitle(title);
        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(16);
        page.setPadding(pad,pad,pad,pad);
        scroll.addView(page);
        setContentView(scroll);
    }
    private void button(String text, Runnable click) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> click.run());
        page.addView(b);
    }
    private void label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        page.addView(t);
    }
    private String title(long id) {
        if (id > 0) {
            TLRPC.User u = controller().getUser(id);
            if (u != null) return UserObject.getUserName(u);
        } else {
            TLRPC.Chat c = controller().getChat(-id);
            if (c != null) return c.title;
        }
        return Long.toString(id);
    }
    private void home() {
        chat = 0;
        screen(parent ? "Настройки родителя" : "Мои чаты");
        button(parent ? "Завершить настройку" : "Настройки родителя", () -> {
            if (parent) { parent = false; home(); } else password();
        });
        if (!parent) {
            for (String key : prefs.getAll().keySet()) if (key.startsWith("chat")) {
                long id = Long.parseLong(key.substring(4));
                button(prefs.getString(key,title(id)), () -> history(id));
            }
            return;
        }
        controller().loadDialogs(0,0,100,false);
        button("Обновить список чатов", this::home);
        for (TLRPC.Dialog d : new ArrayList<>(controller().getAllDialogs())) {
            long id = d.id;
            if (!(d instanceof TLRPC.TL_dialog) || DialogObject.isEncryptedDialog(id) || id == 0) continue;
            CheckBox box = new CheckBox(this);
            box.setText(title(id));
            box.setChecked(allowed(account,"chat",id));
            box.setOnCheckedChangeListener((v,on) -> {
                if (on) {
                    SerializedData bytes = new SerializedData();
                    controller().getInputPeer(id).serializeToStream(bytes);
                    prefs.edit().putString("chat"+id,title(id)).putString("peer"+id,
                        Base64.encodeToString(bytes.toByteArray(),2)).apply();
                    bytes.cleanup();
                }
                else prefs.edit().remove("chat"+id).apply();
            });
            page.addView(box);
            button("Выбрать GIF и стикеры · " + title(id), () -> history(id));
        }
    }
    private void password() {
        SharedPreferences lock = getSharedPreferences("family_lock",0);
        String saved = lock.getString("hash",null);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setInputType(129);
        new AlertDialog.Builder(this).setTitle(saved == null ? "Родитель, задайте пароль (от 8 символов)" : "Пароль родителя").setView(input)
            .setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(dialog,which) -> {
                char[] value = input.getText().toString().toCharArray();
                if (value.length < 8) { toast("Минимум 8 символов"); return; }
                try {
                    byte[] salt = new byte[16];
                    if (saved == null) new SecureRandom().nextBytes(salt);
                    else salt = Base64.decode(lock.getString("salt",""),0);
                    byte[] hash = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                        .generateSecret(new javax.crypto.spec.PBEKeySpec(value,salt,120000,256)).getEncoded();
                    if (saved != null && !MessageDigest.isEqual(hash,Base64.decode(saved,0))) { toast("Неверный пароль"); return; }
                    if (saved == null && !lock.edit().putString("hash",Base64.encodeToString(hash,2)).putString("salt",Base64.encodeToString(salt,2)).commit()) return;
                    parent = true;
                    home();
                } catch (Exception e) { toast("Не удалось открыть настройки"); }
                finally { Arrays.fill(value,'\0'); }
            }).show();
    }
    private void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private boolean permitted(long id) { return allowed(account,"chat",id); }
    private void history(long id) {
        if (!parent && !permitted(id)) { home(); return; }
        chat = id;
        screen(title(id));
        button("Назад",this::home);
        if (!parent) {
            EditText input = new EditText(this);
            input.setHint("Сообщение");
            // Suppress rich input from keyboards.
            input.setInputType(1);
            page.addView(input);
            button("Отправить",() -> {
                String s = input.getText().toString().trim();
                if (permitted(id) && !s.isEmpty()) {
                    SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(s,id));
                    input.setText("");
                }
            });
            button("Разрешённые GIF и стикеры",() -> picker(id));
        }
        LinearLayout messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        page.addView(messages);
        fetch(id,generation,messages);
    }
    private void fetch(long id,int version,LinearLayout rows) {
        TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
        req.peer = controller().getInputPeer(id);
        String cached = prefs.getString("peer"+id,null);
        if (!parent && cached != null) {
            SerializedData data = new SerializedData(Base64.decode(cached,0));
            req.peer = TLRPC.InputPeer.TLdeserialize(data,data.readInt32(false),false);
            data.cleanup();
        }
        req.limit = 80;
        ConnectionsManager.getInstance(account).sendRequest(req,(response,error) -> runOnUiThread(() -> {
            if (version != generation || (!parent && !permitted(id))) return;
            rows.removeAllViews();
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages result = (TLRPC.messages_Messages)response;
                controller().putUsers(result.users,false);
                controller().putChats(result.chats,false);
                List<TLRPC.Message> list = result.messages;
                for (int i = list.size()-1; i >= 0; i--) {
                    TLRPC.Message m = list.get(i);
                    if (!(m instanceof TLRPC.TL_message) || DialogObject.getPeerDialogId(m.peer_id) != id) continue;
                    TLRPC.Document doc = MessageObject.getDocument(m);
                    if (doc instanceof TLRPC.TL_document && (MessageObject.isGifDocument(doc) || MessageObject.isStickerDocument(doc) || MessageObject.isAnimatedStickerDocument(doc,true) || MessageObject.isVideoSticker(doc))) {
                        if (parent || allowed(account,"doc",doc.id)) preview(rows,(TLRPC.TL_document)doc,m,parent,false);
                    } else if (!parent && (m.media == null || m.media instanceof TLRPC.TL_messageMediaEmpty)) {
                        TextView t = new TextView(this);
                        t.setText((m.out ? "Вы: " : "") + m.message);
                        rows.addView(t);
                    }
                }
            } else toast("Не удалось загрузить сообщения");
            if (!parent) timer.postDelayed(() -> fetch(id,version,rows),5000);
        }));
    }
    private void preview(LinearLayout rows,TLRPC.TL_document doc,Object origin,boolean edit,boolean send) {
        BackupImageView img = new BackupImageView(this);
        img.setImage(ImageLocation.getForDocument(doc),"128_128",(Drawable)null,origin);
        rows.addView(img,AndroidUtilities.dp(128),AndroidUtilities.dp(128));
        if (edit) {
            CheckBox b = new CheckBox(this);
            b.setText("Разрешить"); b.setChecked(allowed(account,"doc",doc.id));
            b.setOnCheckedChangeListener((v,on) -> {
                if (!parent) return;
                if (on) {
                    SerializedData data = new SerializedData();
                    doc.serializeToStream(data);
                    prefs.edit().putString("doc"+doc.id,Base64.encodeToString(data.toByteArray(),2)).apply();
                    data.cleanup();
                } else prefs.edit().remove("doc"+doc.id).apply();
            });
            rows.addView(b);
        } else if (send) img.setOnClickListener(v -> {
            if (permitted(chat) && allowed(account,"doc",doc.id)) {
                SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(doc,null,null,chat,null,null,"",null,null,null,true,0,0,0,null,null,false));
                history(chat);
            }
        });
    }
    private void picker(long id) {
        screen("Разрешённые GIF и стикеры");
        button("Назад",() -> history(id));
        for (String k : prefs.getAll().keySet()) if (k.startsWith("doc")) {
            SerializedData data = new SerializedData(Base64.decode(prefs.getString(k,""),0));
            TLRPC.Document d = TLRPC.Document.TLdeserialize(data,data.readInt32(false),false);
            if (d instanceof TLRPC.TL_document && allowed(account,"doc",d.id)) preview(page,(TLRPC.TL_document)d,null,false,true);
            data.cleanup();
        }
    }
    @Override public void onBackPressed() {
        if (chat != 0 || parent) { parent = false; home(); } else super.onBackPressed();
    }
}
