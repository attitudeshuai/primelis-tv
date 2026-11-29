package app.tvkit.modeswitch;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Covers the player's native loop with the opening frame while it seeks and renders again. */
final class VideoWallpaper extends FrameLayout implements TextureView.SurfaceTextureListener {
    private static final String TAG = "PrimelisWallpaper";
    private static final int MAX_FADE_MS = 200;
    private static final int LOOP_TIMEOUT_MS = 2500;

    private enum FrameState { FIRST_FRAME, PLAYING, LOOPING }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final File video;
    private final TextureView texture;
    private final View cover;
    private final Runnable prepare = this::preparePlayer;
    private final Runnable checkLoop = this::checkLoopPosition;
    private final Runnable loopTimeout = () -> revealVideo("loop timeout");
    private Surface output;
    private MediaPlayer player;
    private boolean playRequested;
    private boolean prepared;
    private boolean playing;
    private int duration;
    private int fadeDuration;
    private long loopTailTimestamp;
    private long earliestLoopFrame;
    private long lastFrameTimestamp;
    private FrameState state = FrameState.FIRST_FRAME;

    VideoWallpaper(Context context, File video, View fallback) {
        super(context);
        this.video = video;
        texture = new TextureView(context);
        addView(texture, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        texture.setSurfaceTextureListener(this);

        File poster = posterFile(video);
        Bitmap bitmap = poster.lastModified() >= video.lastModified()
                ? BitmapFactory.decodeFile(poster.getAbsolutePath()) : null;
        if (bitmap == null) {
            cover = fallback;
        } else {
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImageBitmap(bitmap);
            cover = image;
        }
        addView(cover, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    void setPlaying(boolean enabled) {
        if (playRequested == enabled) return;
        playRequested = enabled;
        if (enabled) {
            if (prepared) startPlayer();
            else schedulePrepare();
        } else {
            handler.removeCallbacksAndMessages(null);
            cover.animate().cancel();
            cover.setAlpha(state == FrameState.PLAYING ? 0f : 1f);
            if (playing) {
                playing = false;
                try {
                    player.pause();
                } catch (IllegalStateException e) {
                    releasePlayer();
                }
            }
        }
    }

    private void schedulePrepare() {
        if (playRequested && player == null && texture.isAvailable()) {
            handler.removeCallbacks(prepare);
            handler.postDelayed(prepare, 600);
        }
    }

    private void preparePlayer() {
        SurfaceTexture surfaceTexture = texture.getSurfaceTexture();
        if (!playRequested || player != null || surfaceTexture == null) return;
        try {
            output = new Surface(surfaceTexture);
            player = new MediaPlayer();
            player.setDataSource(video.getAbsolutePath());
            player.setSurface(output);
            player.setLooping(true);
            player.setVolume(0f, 0f);
            player.setOnPreparedListener(media -> {
                if (player != media) return;
                prepared = true;
                duration = media.getDuration();
                fadeDuration = Math.min(MAX_FADE_MS, duration / 8);
                fitVideo(media.getVideoWidth(), media.getVideoHeight());
                if (playRequested) startPlayer();
            });
            player.setOnErrorListener((media, what, extra) -> {
                if (player == media) releasePlayer();
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "could not prepare video wallpaper", e);
            releasePlayer();
        }
    }

    private void startPlayer() {
        try {
            player.start();
            playing = true;
            if (state == FrameState.LOOPING) handler.postDelayed(loopTimeout, LOOP_TIMEOUT_MS);
            else if (state == FrameState.PLAYING) checkLoopPosition();
        } catch (IllegalStateException e) {
            releasePlayer();
        }
    }

    private int position() {
        try {
            return player.getCurrentPosition();
        } catch (IllegalStateException e) {
            releasePlayer();
            return -1;
        }
    }

    private void checkLoopPosition() {
        if (!playing || state != FrameState.PLAYING || fadeDuration < 45) return;
        int position = position();
        if (position < 0) return;
        int remaining = duration - position;
        int lead = fadeDuration + Math.min(80, fadeDuration / 2);
        if (remaining > lead) {
            handler.postDelayed(checkLoop, Math.min(1200, remaining - lead));
            return;
        }
        state = FrameState.LOOPING;
        loopTailTimestamp = lastFrameTimestamp;
        earliestLoopFrame = SystemClock.uptimeMillis() + Math.max(0, remaining - 80);
        cover.animate().alpha(1f).setDuration(Math.max(0, Math.min(fadeDuration, remaining))).start();
        handler.postDelayed(loopTimeout, LOOP_TIMEOUT_MS);
        Log.i(TAG, "covering loop at " + position + " / " + duration + " ms");
    }

    private void revealVideo(String reason) {
        handler.removeCallbacks(loopTimeout);
        state = FrameState.PLAYING;
        cover.animate().alpha(0f).setDuration(Math.max(160, fadeDuration)).start();
        handler.postDelayed(checkLoop, 250);
        Log.i(TAG, reason);
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        long timestamp = surfaceTexture.getTimestamp();
        if (!playing || timestamp == lastFrameTimestamp) return;
        lastFrameTimestamp = timestamp;
        if (state == FrameState.FIRST_FRAME) {
            revealVideo("first video frame ready");
        } else if (state == FrameState.LOOPING) {
            boolean timestampWrapped = loopTailTimestamp - timestamp > 250_000_000L;
            if (!timestampWrapped && SystemClock.uptimeMillis() < earliestLoopFrame) return;
            int position = position();
            if (player != null && (timestampWrapped || (position >= 0 && position < duration / 2))) {
                revealVideo("new loop frame ready at " + position + " ms");
            }
        }
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
        schedulePrepare();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) { }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        releasePlayer();
        return true;
    }

    private void releasePlayer() {
        handler.removeCallbacksAndMessages(null);
        playing = false;
        prepared = false;
        state = FrameState.FIRST_FRAME;
        lastFrameTimestamp = Long.MIN_VALUE;
        cover.animate().cancel();
        cover.setAlpha(1f);
        if (player != null) {
            player.release();
            player = null;
        }
        if (output != null) {
            output.release();
            output = null;
        }
    }

    private void fitVideo(int width, int height) {
        if (width <= 0 || height <= 0) return;
        float scale = Math.max((float) getWidth() / width, (float) getHeight() / height);
        texture.setLayoutParams(new LayoutParams(Math.round(width * scale),
                Math.round(height * scale), Gravity.CENTER));
    }

    static void savePoster(File video) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        Bitmap frame = null;
        Bitmap poster = null;
        AtomicFile file = new AtomicFile(posterFile(video));
        FileOutputStream stream = null;
        try {
            retriever.setDataSource(video.getAbsolutePath());
            frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) return;
            int width = Math.min(1280, frame.getWidth());
            int height = Math.max(1, Math.round((float) frame.getHeight() * width / frame.getWidth()));
            poster = Bitmap.createScaledBitmap(frame, width, height, true);
            stream = file.startWrite();
            if (!poster.compress(Bitmap.CompressFormat.JPEG, 88, stream)) throw new IOException("JPEG encoding failed");
            file.finishWrite(stream);
        } catch (IOException | RuntimeException e) {
            if (stream != null) file.failWrite(stream);
            Log.d(TAG, "could not cache the opening video frame", e);
        } finally {
            if (poster != null && poster != frame) poster.recycle();
            if (frame != null) frame.recycle();
            try {
                retriever.release();
            } catch (Exception ignored) { }
        }
    }

    private static File posterFile(File video) {
        return new File(video.getParentFile(), "wallpaper_poster.jpg");
    }
}
