package com.konocam.app;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.BaseGlShaderProgram;
import com.getcapacitor.JSObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Media3 owns decoder/encoder surfaces; no video frame is read back to the CPU. */
@UnstableApi
final class KonoVideoShader extends BaseGlShaderProgram {
    private final JSObject recipe, effects, filter;
    private final KonoFilmResponse film;
    private final boolean darkroom;
    private final KonoGpuProcessor.OverlayLayer overlay;
    private final int focusAxis;
    private int program;
    private int lutTexture, width, height;
    private float[] focusWeights,overlayTransform;
    private int focusRadius;
    private final FloatBuffer vertices = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder())
        .asFloatBuffer().put(new float[]{-1,-1,0,0, 1,-1,1,0, -1,1,0,1, 1,1,1,1});

    KonoVideoShader(JSObject recipe, boolean darkroom) throws VideoFrameProcessingException {
        this(recipe,darkroom,null);
    }
    KonoVideoShader(JSObject recipe, boolean darkroom,KonoGpuProcessor.OverlayLayer overlay) throws VideoFrameProcessingException {
        this(recipe,darkroom,overlay,0);
    }
    KonoVideoShader(JSObject recipe, boolean darkroom,KonoGpuProcessor.OverlayLayer overlay,int focusAxis) throws VideoFrameProcessingException {
        super(false, 1);
        this.recipe = recipe;
        this.darkroom = darkroom;
        this.overlay=overlay;
        this.focusAxis=focusAxis;
        try {
            effects = recipe.getJSObject("effects", new JSObject());
            filter = recipe.getJSObject("filter",new JSObject());
            film = KonoFilmResponse.forCamera(filter.optString("name"));
            String fragment = focusAxis>0 ? KonoFocusSoftness.GLSL : overlay!=null ? KonoGpuProcessor.OVERLAY_FRAGMENT_SHADER
                .replace("vec2(vTexCoord.x, 1.0 - vTexCoord.y)","vTexCoord")
                .replace("vec3(vTexCoord, 1.0)","vec3(vTexCoord.x,1.0-vTexCoord.y,1.0)")
                : darkroom ? KonoDarkroom.GLSL.replace("1.0-clamp(p.y,0.0,1.0)", "clamp(p.y,0.0,1.0)")
                : KonoGpuProcessor.FRAGMENT_SHADER;
            program = link(KonoGpuProcessor.VERTEX_SHADER, fragment);
            if (focusAxis==0 && (!darkroom || overlay!=null)) {
                int[] textures = new int[1]; GLES20.glGenTextures(1, textures, 0); lutTexture = textures[0];
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexture);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
                Bitmap atlas;
                if(overlay!=null)atlas=overlay.bitmap;
                else {
                    byte[] lut=android.util.Base64.decode(recipe.getString("lutBase64"),android.util.Base64.DEFAULT);
                    if(lut.length!=32*32*32*3)throw new IllegalArgumentException("Invalid video LUT");
                    atlas=KonoGpuProcessor.lutBitmap(lut);
                }
                try { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, atlas, 0); }
                finally { if(overlay==null)atlas.recycle(); }
            }
        } catch (Exception error) {
            if(program!=0)GLES20.glDeleteProgram(program);
            if(lutTexture!=0)GLES20.glDeleteTextures(1,new int[]{lutTexture},0);
            throw new VideoFrameProcessingException(error);
        }
    }

    @Override public Size configure(int width, int height) {
        this.width = width; this.height = height;
        if(focusAxis>0) {
            float sigma=KonoFocusSoftness.sigma(width,height,filter.optDouble("focusSoftnessPercent",.03));
            focusWeights=KonoFocusSoftness.kernel(sigma);focusRadius=Math.min(32,(int)Math.ceil(3*sigma));
        }
        if(overlay!=null)overlayTransform=KonoGpuProcessor.destinationToOverlayTransform(overlay,width,height);
        return new Size(width, height);
    }

    @Override public void drawFrame(int inputTexId, long presentationTimeUs) throws VideoFrameProcessingException {
        GLES20.glUseProgram(program);
        vertices.position(0);
        int position = GLES20.glGetAttribLocation(program, "aPosition");
        GLES20.glEnableVertexAttribArray(position); GLES20.glVertexAttribPointer(position,2,GLES20.GL_FLOAT,false,16,vertices);
        vertices.position(2);
        int uv = GLES20.glGetAttribLocation(program,"aTexCoord");
        GLES20.glEnableVertexAttribArray(uv); GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,16,vertices);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,inputTexId);
        GLES20.glUniform1i(location(darkroom || overlay!=null ? "uBase" : "uSource"),0);
        GLES20.glUniform2f(location("uPixel"),1f/width,1f/height);
        uniform("uExposure",value("exposure"));
        uniform("uOriginalRainbow",film.originalRainbow?1:0);
        if(focusAxis>0) {
            uniform("uFramebufferInput",0);
            GLES20.glUniform2f(location("uStep"),focusAxis==1?1f/width:0,focusAxis==2?1f/height:0);
            GLES20.glUniform1i(location("uRadius"),focusRadius);
            GLES20.glUniform1fv(location("uWeights[0]"),focusWeights.length,focusWeights,0);
        } else if(overlay!=null) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,lutTexture);
            GLES20.glUniform1i(location("uOverlay"),1);
            GLES20.glUniform1i(location("uBlendMode"),overlay.blendMode);
            uniform("uAlpha",overlay.alpha);uniform("uTiled",overlay.tiled?1:0);
            GLES20.glUniformMatrix3fv(location("uDestinationToOverlay"),1,false,overlayTransform,0);
        } else if (darkroom) {
            uniform("uRadius",KonoDarkroom.radius(width,height));
            uniform("uLith",film.lith?1:0);
            uniform("uGrain",recipe.optBoolean("videoGrain") ? Math.max(.25f,value("nomoGrain")/10f)*film.grainStrength : 0);
            uniform("uPitch",Math.max(.75f,Math.min(width,height)/1600f)*film.grainSize);
            uniform("uSeed",frameSeed(recipe.optLong("capturedAt"),presentationTimeUs));
            uniform("uRainbowEnabled",0);
        } else {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,lutTexture);
            GLES20.glUniform1i(location("uCameraLut"),1);
            uniform("uIntensity",(float)Math.max(0,Math.min(1,recipe.optDouble("intensity",1))));
            for (String name:new String[]{"contrast","saturation","temperature","tint","fade","highlight","shadow","sharpen"})
                uniform("u"+Character.toUpperCase(name.charAt(0))+name.substring(1),value(name));
            uniform("uSoftness",value("disposableSoftness"));
            GLES20.glUniform3f(location("uFilmTint"),film.red,film.green,film.blue);
            uniform("uFilmSize",film.grainSize); uniform("uFilmKnee",film.knee);
            uniform("uFilmGrain",0); uniform("uFilmSeed",0); uniform("uFilmLab",film.singleUseLab?1:0);
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        int error=GLES20.glGetError();
        if(error!=GLES20.GL_NO_ERROR)throw new VideoFrameProcessingException("Video GPU error: "+error);
    }

    static float frameSeed(long clipSeed,long timeUs) {
        return Math.floorMod(clipSeed+timeUs*31,100003)/97f;
    }
    private float value(String name) {
        JSObject effect=effects.getJSObject(name);
        return effect!=null && effect.optBoolean("enabled")?(float)effect.optDouble("value"):0;
    }
    private int location(String name) {return GLES20.glGetUniformLocation(program,name);}
    private void uniform(String name,float value) {GLES20.glUniform1f(location(name),value);}
    @Override public void release() throws VideoFrameProcessingException {
        GLES20.glDeleteProgram(program);
        if(lutTexture!=0)GLES20.glDeleteTextures(1,new int[]{lutTexture},0);
        super.release();
    }
    private static int link(String vertex,String fragment) {
        int v=compile(GLES20.GL_VERTEX_SHADER,vertex), f=compile(GLES20.GL_FRAGMENT_SHADER,fragment);
        int program=GLES20.glCreateProgram();GLES20.glAttachShader(program,v);GLES20.glAttachShader(program,f);
        GLES20.glLinkProgram(program);GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);
        int[] linked=new int[1];GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0);
        if(linked[0]==0) {String error=GLES20.glGetProgramInfoLog(program);GLES20.glDeleteProgram(program);throw new IllegalStateException(error);}
        return program;
    }
    private static int compile(int type,String source) {
        int shader=GLES20.glCreateShader(type);GLES20.glShaderSource(shader,source);GLES20.glCompileShader(shader);
        int[] compiled=new int[1];GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,compiled,0);
        if(compiled[0]==0) {String error=GLES20.glGetShaderInfoLog(shader);GLES20.glDeleteShader(shader);throw new IllegalStateException(error);}
        return shader;
    }
}
