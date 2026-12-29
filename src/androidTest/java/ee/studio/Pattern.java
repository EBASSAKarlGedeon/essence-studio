package ee.studio;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import androidx.camera.core.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

/**
 * Test-only camera sink. Keep hardware frame timestamps but never sample camera pixels.
 * Encoder surfaces receive only opaque green with a moving gold vertical bar.
 */
final class Pattern implements SurfaceProcessor {
    final HandlerThread worker = new HandlerThread("Synthetic-capture");
    final Handler handler;
    final Executor executor;
    final AtomicInteger frames = new AtomicInteger();
    volatile Throwable failure;
    private EGLDisplay display;
    private EGLContext context;
    private EGLConfig config;
    private EGLSurface idle;
    private final Map<SurfaceOutput,EGLSurface> targets = new LinkedHashMap<>();

    Pattern() {
        worker.start();
        handler = new Handler(worker.getLooper());
        executor = task -> handler.post(() -> {
            try { task.run(); }
            catch (Throwable ex) { failure = ex; }
        });
    }

    CameraEffect effect() {
        return new CameraEffect(CameraEffect.PREVIEW | CameraEffect.VIDEO_CAPTURE, executor, this, err -> failure = err) {};
    }

    private void check(boolean good) {
        if (!good) throw new IllegalStateException("EGL error " + eglGetError());
    }

    private void init() {
        if (context != null) return;
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        check(eglInitialize(display, new int[2], 0, new int[2], 0));
        int[] attrs = { EGL_RED_SIZE,8, EGL_GREEN_SIZE,8, EGL_BLUE_SIZE,8,
            EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE,EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
            0x3142,1, EGL_NONE }; // EGL_RECORDABLE_ANDROID
        EGLConfig[] configs = new EGLConfig[1];
        check(eglChooseConfig(display, attrs, 0, configs, 0, 1, new int[1], 0));
        config = configs[0];
        context = eglCreateContext(display,config,EGL_NO_CONTEXT,
            new int[]{EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},0);
        idle = eglCreatePbufferSurface(display,config,
            new int[]{EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE},0);
        check(eglMakeCurrent(display,idle,idle,context));
    }

    @Override public void onInputSurface(SurfaceRequest request) {
        init();
        int[] tex = new int[1];
        glGenTextures(1,tex,0);
        SurfaceTexture input = new SurfaceTexture(tex[0]);
        input.setDefaultBufferSize(request.getResolution().getWidth(),request.getResolution().getHeight());
        input.setOnFrameAvailableListener(src -> {
            try { draw(src); } catch (Throwable t) { failure=t; }
        },handler);
        Surface source = new Surface(input);
        request.provideSurface(source,executor,done -> {
            input.setOnFrameAvailableListener(null);
            source.release();
            input.release();
            glDeleteTextures(1,tex,0);
        });
    }

    @Override public void onOutputSurface(SurfaceOutput output) {
        init();
        Surface s=output.getSurface(executor,event -> {
            EGLSurface old=targets.remove(output);
            if(old!=null)eglDestroySurface(display,old);
            output.close();
        });
        EGLSurface win=eglCreateWindowSurface(display,config,s,new int[]{EGL_NONE},0);
        check(win!=EGL_NO_SURFACE);
        targets.put(output,win);
    }

    private void draw(SurfaceTexture src) {
        src.updateTexImage();
        long timestamp=src.getTimestamp();
        for (var e : targets.entrySet()) {
            EGLSurface win=e.getValue();
            check(eglMakeCurrent(display,win,win,context));
            int width=e.getKey().getSize().getWidth(),height=e.getKey().getSize().getHeight();
            glDisable(GL_SCISSOR_TEST);
            glClearColor(0.03f,0.24f,0.20f,1);
            glClear(GL_COLOR_BUFFER_BIT);
            glEnable(GL_SCISSOR_TEST);
            glScissor((int)((timestamp/1_000_000L%1000L)*(width-40)/1000),0,40,height);
            glClearColor(1,0.82f,0.45f,1);
            glClear(GL_COLOR_BUFFER_BIT);
            glDisable(GL_SCISSOR_TEST);
            check(EGLExt.eglPresentationTimeANDROID(display,win,timestamp));
            check(eglSwapBuffers(display,win));
            frames.incrementAndGet();
        }
        check(eglMakeCurrent(display,idle,idle,context));
    }
    void close() {
        executor.execute(() -> {
            if(context!=null) {
                eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
                for (var e: targets.entrySet()) {
                    eglDestroySurface(display,e.getValue());
                    e.getKey().close();
                }
                targets.clear();
                eglDestroySurface(display,idle);
                eglDestroyContext(display,context);
                eglReleaseThread();
                eglTerminate(display);
            }
            worker.quitSafely();
        });
    }
}

