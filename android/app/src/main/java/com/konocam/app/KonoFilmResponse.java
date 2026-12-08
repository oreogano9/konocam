package com.konocam.app;

/** Film beta v1: deliberately restrained creative profiles, not measured stock emulation. */
final class KonoFilmResponse {
    final float red, green, blue, grainSize, grainStrength, knee;
    final boolean lith;
    final boolean singleUseLab;
    final boolean originalRainbow;

    private KonoFilmResponse(boolean originalRainbow) {
        red = green = blue = 0;
        grainSize = 1; grainStrength = 0; knee = 1;
        lith = singleUseLab = false;
        this.originalRainbow = originalRainbow;
    }

    private KonoFilmResponse(float red, float green, float blue, float grainSize, float knee) {
        this(red, green, blue, grainSize, 1f, knee, false, false);
    }

    private KonoFilmResponse(float red, float green, float blue, float grainSize, float knee, boolean lith) {
        this(red, green, blue, grainSize, 1f, knee, lith, false);
    }

    private KonoFilmResponse(float red, float green, float blue, float grainSize, float grainStrength, float knee, boolean lith, boolean singleUseLab) {
        this.red = red; this.green = green; this.blue = blue;
        this.grainSize = grainSize; this.grainStrength = grainStrength; this.knee = knee;
        this.lith = lith;
        this.singleUseLab = singleUseLab;
        this.originalRainbow = false;
    }

    static KonoFilmResponse forCamera(String name) {
        return switch (name) {
            case "Rainbow" -> new KonoFilmResponse(true);
            case "SPK - PRO 400H" -> new KonoFilmResponse(0, 0, 0, 2.50f, 3.40f, .86f, false, true);
            case "Lith Print" -> new KonoFilmResponse(0, 0, 0, 1.35f, .84f, true);
            case "Ektar 100" -> new KonoFilmResponse(0, 0, 0, .65f, .88f);
            case "135 GR", "120 SG", "BOOTH", "135 M3", "ROMA", "Pen", "135 A", "620 B" ->
                new KonoFilmResponse(0, 0, 0, 1.25f, .80f);
            // KONO original: teal-blue shadow tint, coarser grain, early knee for streetlight highlights.
            case "Night Bus" -> new KonoFilmResponse(-.010f, .003f, .018f, 1.3f, .79f);
            // KONO original: warm consumer 400 colour neg, visible grain.
            case "UM 400" -> new KonoFilmResponse(.007f, .004f, -.008f, 1.3f, .82f);
            case "FUNSAVER Daylight" -> new KonoFilmResponse(.003f, .001f, -.003f, 1.1f, .84f);
            case "FUNSAVER Classic", "FUNSAVER Flash", "TOY K", "TOY F", "TOY X", "McDonald’s", "EATS", "135 B" ->
                new KonoFilmResponse(.009f, .001f, -.012f, 1.35f, .80f);
            case "135 Ti", "135 SP", "135 M", "WETZLAR", "135 M6", "minilux" ->
                new KonoFilmResponse(-.007f, .004f, -.003f, .85f, .84f);
            default -> new KonoFilmResponse(-.005f, -.001f, .012f, 1f, .82f);
        };
    }

    // Included in the existing GLES pass so film processing needs no additional bitmap.
    static final String GLSL = """
        uniform vec3 uFilmTint;
        uniform float uFilmSize;
        uniform float uFilmKnee;
        uniform float uFilmGrain;
        uniform float uFilmSeed;
        uniform float uFilmLab;
        uniform float uOriginalRainbow;
        float filmHash(vec2 p) {
            vec3 q = fract(vec3(p.x, p.y, p.x) * 0.1031);
            q += dot(q, q.yzx + 33.33);
            return fract((q.x + q.y) * q.z) - 0.5;
        }
        vec3 filmResponse(vec3 color, vec2 pixel) {
            if (uOriginalRainbow > 0.5) return clamp(color, 0.0, 1.0);
            color = max(color, vec3(0.0));
            float y = dot(color, vec3(0.2126, 0.7152, 0.0722));
            float under = clamp(-uExposure / 2.0, 0.0, 1.0);
            float over = clamp(uExposure / 2.0, 0.0, 1.0);
            float shadows = 1.0 - smoothstep(0.05, 0.42, y);
            // Protect warm midtones; tint fades out completely before bright skin.
            float skin = smoothstep(0.0, 0.10, color.r-color.b) * smoothstep(0.0, 0.06, color.r-color.g);
            color = mix(color, vec3(y), under * shadows * 0.16);
            color *= 1.0 - under * shadows * 0.10;
            color += uFilmTint * shadows * smoothstep(0.0, 0.06, y) * (1.0-skin*0.75) * (1.0+under*0.5);
            color = mix(color, vec3(y), over * 0.06);
            color += uFilmTint * over * 0.22 * smoothstep(0.25, 0.8, y);
            float peak = max(color.r, max(color.g, color.b));
            float knee = uFilmKnee - over * 0.05;
            if (peak > knee) {
                float span = 1.0-knee;
                float rolled = knee + span*(1.0-exp(-(peak-knee)/span));
                color *= rolled/peak;
            }
            y = dot(color, vec3(0.2126, 0.7152, 0.0722));
            float pitch = max(0.75, min(1.0/uPixel.x, 1.0/uPixel.y)/1600.0) * uFilmSize;
            vec2 p = pixel/pitch + vec2(uFilmSeed, uFilmSeed*0.37);
            float fine = filmHash(floor(p));
            float coarse = filmHash(floor(p*0.53)+vec2(17.0, 91.0));
            float weight = 1.0-smoothstep(0.08, 0.65, y);
            float noise = mix(fine, coarse, weight*0.38);
            float amplitude = uFilmGrain * 0.075 * (0.40+0.60*weight) * (1.0+under*0.8);
            amplitude *= smoothstep(0.005, 0.06, y) * (1.0-smoothstep(0.88, 1.0, y));
            return clamp(color + vec3(noise*amplitude), 0.0, 1.0);
        }
        """;

    void apply(float[] c, float exposure, float grain, int seed, int x, int y, int width, int height) {
        if (originalRainbow) return;
        for (int i=0;i<3;i++) c[i]=Math.max(0,c[i]);
        float luma=c[0]*.2126f+c[1]*.7152f+c[2]*.0722f;
        float under=clamp(-exposure/2), over=clamp(exposure/2);
        float shadow=1-smooth(.05f,.42f,luma);
        float skin=smooth(0,.10f,c[0]-c[2])*smooth(0,.06f,c[0]-c[1]);
        float tintScale=shadow*smooth(0,.06f,luma)*(1-skin*.75f)*(1+under*.5f);
        for(int i=0;i<3;i++) {
            float tint=i==0?red:i==1?green:blue;
            c[i]=(c[i]+(luma-c[i])*under*shadow*.16f)*(1-under*shadow*.10f)+tint*tintScale;
            c[i]+=(luma-c[i])*over*.06f;
            c[i]+=tint*over*.22f*smooth(.25f,.8f,luma);
        }
        float peak=Math.max(c[0],Math.max(c[1],c[2])), k=knee-over*.05f;
        if(peak>k) {
            float span=1-k, scale=(k+span*(1-(float)Math.exp(-(peak-k)/span)))/peak;
            for(int i=0;i<3;i++) c[i]*=scale;
        }
        luma=c[0]*.2126f+c[1]*.7152f+c[2]*.0722f;
        float pitch=Math.max(.75f,Math.min(width,height)/1600f)*grainSize;
        float px=x/pitch+seed, py=y/pitch+seed*.37f;
        float fine=hash((float)Math.floor(px),(float)Math.floor(py));
        float coarse=hash((float)Math.floor(px*.53f)+17,(float)Math.floor(py*.53f)+91);
        float weight=1-smooth(.08f,.65f,luma);
        float noise=fine+(coarse-fine)*weight*.38f;
        float amplitude=grain*.075f*(.40f+.60f*weight)*(1+under*.8f);
        amplitude*=smooth(.005f,.06f,luma)*(1-smooth(.88f,1,luma));
        for(int i=0;i<3;i++) c[i]=clamp(c[i]+noise*amplitude);
    }

    private static float hash(float x,float y) {
        float a=fract(x*.1031f), b=fract(y*.1031f), c=a;
        float d=a*(b+33.33f)+b*(c+33.33f)+c*(a+33.33f);
        a+=d; b+=d; c+=d;
        return fract((a+b)*c)-.5f;
    }
    private static float fract(float x) { return x-(float)Math.floor(x); }
    static float clamp(float x) { return Math.max(0,Math.min(1,x)); }
    private static float smooth(float a,float b,float x) { float t=clamp((x-a)/(b-a)); return t*t*(3-2*t); }
}
