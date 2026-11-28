package app.tvkit.modeswitch;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.widget.FrameLayout;

/**
 * 焦点框：外圈画在卡片外面（不随卡片缩放画），所以卡片的圆角永远不会被切。
 * 和首页卡片用的是同一套参数，保持视觉一致。
 */
public class RingSlot extends FrameLayout {

    private final float cardRadius;
    private final float width;
    private final float scale;
    private final float gap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float insetX;
    private float insetY;
    private float radius;
    private float focus;
    private ValueAnimator animator;

    public RingSlot(Context c, float cardRadius, float width, float scale, float gap) {
        super(c);
        this.cardRadius = cardRadius;
        this.width = width;
        this.scale = scale;
        this.gap = gap;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        float cardW = getWidth() - getPaddingLeft() - getPaddingRight();
        float cardH = getHeight() - getPaddingTop() - getPaddingBottom();
        float gx = cardW * (scale - 1f) / 2f;
        float gy = cardH * (scale - 1f) / 2f;
        float min = width / 2f;
        insetX = Math.max(min, getPaddingLeft() - gx - gap);
        insetY = Math.max(min, getPaddingTop() - gy - gap);
        radius = cardRadius * scale + gap;
    }

    public void setRingFocused(boolean focused) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(focus, focused ? 1f : 0f);
        animator.setDuration(180);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                focus = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (focus <= 0f) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(withAlpha(0xFFFFFFFF, (int) (0x42 * focus)));
        box.set(insetX, insetY, getWidth() - insetX, getHeight() - insetY);
        canvas.drawRoundRect(box, radius, radius, paint);
    }

    private static int withAlpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
