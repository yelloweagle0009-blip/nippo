package jp.nippo.koyomi;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/** 月の形を1つ描く小さな部品 */
public class MoonView extends View {
    private double age = 0;

    public MoonView(Context c) { super(c); setClickable(true); }

    public void setAge(double a) { age = a; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float r = Math.min(getWidth(), getHeight()) / 2f - 2;
        MoonDraw.draw(c, getWidth() / 2f, getHeight() / 2f, r, age);
    }
}
