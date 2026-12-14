package com.family.photoretouch;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 첫 화면: 카메라 / 사진 보정 / 여러 장 보정 */
public class MainActivity extends Activity {
    private static final int REQ_PICK = 10;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.lightBars(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.WHITE);
        int pad = Ui.dp(this, 24);
        root.setPadding(pad, Ui.dp(this, 48), pad, pad);

        TextView title = Ui.text(this, "포토리터치", 30, Ui.TEXT, true);
        root.addView(title);
        TextView sub = Ui.text(this, "찍으면서 보정하고, 찍은 뒤에도 보정해요", 15, Ui.SUB, false);
        sub.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 32));
        root.addView(sub);

        root.addView(card("카메라", "실시간 필터와 피부 보정을 보면서 촬영", Ui.ACCENT, true,
                v -> startActivity(new Intent(this, CameraActivity.class))));
        root.addView(card("사진 보정", "갤러리 사진을 불러와서 보정", 0xFF10B981, true, v -> pick()));
        root.addView(card("여러 장 한 번에 보정", "2단계 업데이트에서 추가돼요", 0xFF9CA3AF, false,
                v -> Toast.makeText(this, "2단계 업데이트에서 추가돼요", Toast.LENGTH_SHORT).show()));

        View space = new View(this);
        root.addView(space, new LinearLayout.LayoutParams(1, 0, 1f));
        TextView foot = Ui.text(this, "저장 위치: 갤러리 › " + ImageIO.ALBUM + " 앨범", 13, Ui.SUB, false);
        foot.setGravity(Gravity.CENTER);
        root.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
    }

    private View card(String title, String desc, int color, boolean enabled, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 18);
        c.setPadding(p, p, p, p);
        c.setBackground(Ui.round(Ui.SOFT, Ui.dp(this, 16), 0, 0));
        c.setOnClickListener(click);
        if (!enabled) c.setAlpha(0.6f);

        View dot = new View(this);
        dot.setBackground(Ui.oval(color, 0, 0));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        dl.rightMargin = Ui.dp(this, 16);
        c.addView(dot, dl);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, title, 18, Ui.TEXT, true));
        TextView d = Ui.text(this, desc, 14, Ui.SUB, false);
        d.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(d);
        c.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(this, 12);
        c.setLayoutParams(lp);
        return c;
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "사진을 고를 앱이 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null && data.getClipData() != null && data.getClipData().getItemCount() > 0) {
            uri = data.getClipData().getItemAt(0).getUri();
        }
        if (uri == null) return;
        Intent e = new Intent(this, EditorActivity.class);
        e.setData(uri);
        e.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(e);
    }
}
