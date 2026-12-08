package com.konocam.app;

import android.opengl.GLES20;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlProgram;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.BaseGlShaderProgram;

@UnstableApi
final class KonoRollingShutterEffect extends BaseGlShaderProgram {
    private final KonoRollingShutter.Plan plan;
    private final GlProgram program;
    private final float[] motion = new float[4];

    KonoRollingShutterEffect(KonoRollingShutter.Plan plan, boolean useHdr) throws VideoFrameProcessingException {
        super(useHdr, 1);
        this.plan = plan;
        try {
            program = new GlProgram(KonoGpuProcessor.VERTEX_SHADER, """
                precision highp float;
                varying vec2 vTexCoord;
                uniform sampler2D uSource;
                uniform vec4 uMotion;
                uniform float uAspect;
                uniform vec2 uReadout;
                uniform float uLimit;
                void main() {
                    vec2 p = (vTexCoord - 0.5) * vec2(1.0, -1.0);
                    vec2 velocity = uMotion.xy + uMotion.z * p
                        + uMotion.w * vec2(-p.y * uAspect, p.x / uAspect);
                    vec2 shift = clamp(dot(p, uReadout) * velocity, -uLimit, uLimit);
                    gl_FragColor = texture2D(uSource, vTexCoord + shift * vec2(1.0, -1.0));
                }
                """);
            program.setBufferAttribute("aPosition", new float[]{-1,-1, 1,-1, -1,1, 1,1}, 2);
            program.setBufferAttribute("aTexCoord", new float[]{0,0, 1,0, 0,1, 1,1}, 2);
            program.setFloatUniform("uAspect", plan.height() / (float) plan.width());
            program.setFloatsUniform("uReadout", new float[]{plan.axis() == 0 ? plan.fraction() : 0,
                plan.axis() == 1 ? plan.fraction() : 0});
            program.setFloatUniform("uLimit", KonoRollingShutter.EDGE_LIMIT);
        } catch (GlUtil.GlException error) {
            throw new VideoFrameProcessingException(error);
        }
    }

    @Override public Size configure(int width, int height) { return new Size(width, height); }

    @Override public void drawFrame(int inputTexId, long timeUs) throws VideoFrameProcessingException {
        KonoRollingShutter.Motion m = plan.at(timeUs);
        motion[0] = m.x() / plan.width();
        motion[1] = m.y() / plan.height();
        motion[2] = m.zoom();
        motion[3] = m.roll();
        try {
            program.use();
            program.setSamplerTexIdUniform("uSource", inputTexId, 0);
            program.setFloatsUniform("uMotion", motion);
            program.bindAttributesAndUniforms();
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GlUtil.checkGlError();
        } catch (GlUtil.GlException error) {
            throw new VideoFrameProcessingException(error, timeUs);
        }
    }

    @Override public void release() throws VideoFrameProcessingException {
        try { program.delete(); }
        catch (GlUtil.GlException error) { throw new VideoFrameProcessingException(error); }
        finally { super.release(); }
    }
}
