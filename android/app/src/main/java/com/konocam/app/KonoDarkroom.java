package com.konocam.app;

/** Bounded film-inspired approximations, not a measured chemical simulation. */
final class KonoDarkroom {
    private KonoDarkroom() {}

    static int radius(int width, int height) {
        return Math.max(1, Math.min(6, Math.round(Math.min(width, height) / 800f)));
    }

    static final String GLSL = """
        precision highp float;
        varying vec2 vTexCoord;
        uniform sampler2D uBase;
        uniform vec2 uPixel;
        uniform float uRadius;
        uniform float uLith;
        uniform float uGrain;
        uniform float uPitch;
        uniform float uSeed;
        uniform float uExposure;
        uniform float uRainbowEnabled;
        uniform float uOriginalRainbow;
        uniform vec3 uRainbowTint;
        float hashCell(vec2 p) {
            vec3 q = fract(vec3(p.x, p.y, p.x) * 0.1031);
            q += dot(q, q.yzx + 33.33);
            return fract((q.x + q.y) * q.z);
        }
        float grainNoise(vec2 pixel) {
            vec2 seed = vec2(uSeed, uSeed * 0.37);
            float fine = hashCell(floor(pixel) + seed) - 0.5;
            // Rotate the correlated component; do not place one disk per square cell.
            vec2 p = vec2(pixel.x*0.8-pixel.y*0.6, pixel.x*0.6+pixel.y*0.8)/uPitch;
            vec2 cell = floor(p);
            vec2 f = fract(p);
            f = f*f*f*(f*(f*6.0-15.0)+10.0);
            seed += vec2(71.0, 193.0);
            float coarse = mix(mix(hashCell(cell+seed),hashCell(cell+seed+vec2(1.0,0.0)),f.x),
                mix(hashCell(cell+seed+vec2(0.0,1.0)),hashCell(cell+seed+vec2(1.0)),f.x),f.y)-0.5;
            return fine*0.65+coarse*0.55;
        }
        vec3 at(vec2 p) {
            return texture2D(uBase, vec2(clamp(p.x,0.0,1.0), 1.0-clamp(p.y,0.0,1.0))).rgb;
        }
        void main() {
            vec3 c = at(vTexCoord);
            if (uOriginalRainbow > 0.5) {
                gl_FragColor = vec4(c, 1.0);
                return;
            }
            vec3 surround = (at(vTexCoord+vec2(uRadius*uPixel.x,0.0))
                +at(vTexCoord-vec2(uRadius*uPixel.x,0.0))
                +at(vTexCoord+vec2(0.0,uRadius*uPixel.y))
                +at(vTexCoord-vec2(0.0,uRadius*uPixel.y)))*0.25;
            float y = dot(c,vec3(0.2126,0.7152,0.0722));
            float nearY = dot(surround,vec3(0.2126,0.7152,0.0722));
            // A small density-space adjacency term, capped to avoid obvious halos.
            float delta = clamp(log((y+0.02)/(nearY+0.02)), -0.30, 0.30)*0.06;
            c *= exp(delta);
            // Cross-layer inhibition preserves neutrals and is reduced on warm colors.
            vec3 density = -log(max(c,vec3(0.004)));
            float meanDensity = dot(density,vec3(0.333333333));
            float skin = smoothstep(0.0,0.10,c.r-c.b)*smoothstep(0.0,0.06,c.r-c.g);
            c *= exp(-clamp(density-meanDensity,vec3(-0.5),vec3(0.5))*0.04*(1.0-skin*0.75));
            y = dot(c,vec3(0.2126,0.7152,0.0722));
            // Scan/print stage acts on developed tones before adding the sampled texture.
            if (uLith > 0.5) {
                float ink = smoothstep(0.03,0.56,y);
                float tone = mix(y*0.24,y,ink);
                float warm = smoothstep(0.15,0.8,tone);
                c = vec3(tone) * mix(vec3(1.0),vec3(1.0,0.92,0.78),warm);
            } else {
                // Gentle diffuse-scan toe: preserves white/black, no global fog layer.
                c = c + 0.012*c*(1.0-c)*(1.0-c);
            }
            float noise = 0.0;
            if (uGrain > 0.0) {
              vec2 pixel = vTexCoord/uPixel;
              noise = grainNoise(pixel);
            }
            float shadows = 1.0-smoothstep(0.08,0.65,y);
            float amplitude = uGrain*0.055*(0.40+0.60*shadows);
            amplitude *= 1.0+clamp(-uExposure/2.0,0.0,1.0)*0.8;
            amplitude *= smoothstep(0.005,0.06,y)*(1.0-smoothstep(0.88,1.0,y));
            amplitude *= mix(1.0,1.0+shadows,uLith);
            c = clamp(c+noise*amplitude,0.0,1.0);
            if (uRainbowEnabled > 0.5) c = c*(0.3*c+0.6*uRainbowTint*(1.0-c))+0.7*c;
            gl_FragColor = vec4(c,1.0);
        }
        """;

    static void apply(float[] c, float nearY, float grain, float pitch, int seed,
                      int x, int yPixel, float exposure, boolean lith) {
        float y = luma(c);
        float delta = Math.max(-.30f, Math.min(.30f, (float)Math.log((y+.02f)/(nearY+.02f))))*.06f;
        float scale = (float)Math.exp(delta);
        for (int i=0;i<3;i++) c[i]*=scale;
        float dr=-(float)Math.log(Math.max(.004f,c[0]));
        float dg=-(float)Math.log(Math.max(.004f,c[1]));
        float db=-(float)Math.log(Math.max(.004f,c[2]));
        float mean=(dr+dg+db)/3;
        float skin=smooth(0,.10f,c[0]-c[2])*smooth(0,.06f,c[0]-c[1]);
        for (int i=0;i<3;i++) {
            float d=i==0?dr:i==1?dg:db;
            c[i]*=(float)Math.exp(-Math.max(-.5f,Math.min(.5f,d-mean))*.04f*(1-skin*.75f));
        }
        y=luma(c);
        if (lith) {
            float ink=smooth(.03f,.56f,y), tone=y*.24f+(y-y*.24f)*ink;
            float warm=smooth(.15f,.8f,tone);
            c[0]=tone; c[1]=tone*(1-.08f*warm); c[2]=tone*(1-.22f*warm);
        } else {
            for (int i=0;i<3;i++) c[i]+=.012f*c[i]*(1-c[i])*(1-c[i]);
        }
        if (grain > 0) {
            float noise=grainNoise(x+.5f,yPixel+.5f,pitch,seed);
            float shadows=1-smooth(.08f,.65f,y);
            float amplitude=grain*.055f*(.40f+.60f*shadows)*(1+clamp(-exposure/2)*.8f);
            amplitude*=smooth(.005f,.06f,y)*(1-smooth(.88f,1,y));
            if (lith) amplitude*=1+shadows;
            for (int i=0;i<3;i++) c[i]+=noise*amplitude;
        }
        for (int i=0;i<3;i++) c[i]=clamp(c[i]);
    }

    static float grainNoise(float x,float y,float pitch,int seed) {
        float sx=seed, sy=seed*.37f;
        float fine=hashCell((float)Math.floor(x)+sx,(float)Math.floor(y)+sy)-.5f;
        float px=(x*.8f-y*.6f)/pitch, py=(x*.6f+y*.8f)/pitch;
        float cx=(float)Math.floor(px), cy=(float)Math.floor(py);
        float fx=quintic(fract(px)), fy=quintic(fract(py));
        sx+=71; sy+=193;
        float north=mix(hashCell(cx+sx,cy+sy),hashCell(cx+sx+1,cy+sy),fx);
        float south=mix(hashCell(cx+sx,cy+sy+1),hashCell(cx+sx+1,cy+sy+1),fx);
        return fine*.65f+(mix(north,south,fy)-.5f)*.55f;
    }
    private static float hashCell(float x,float y) {
        float a=fract(x*.1031f), b=fract(y*.1031f), c=a;
        float d=a*(b+33.33f)+b*(c+33.33f)+c*(a+33.33f);
        a+=d; b+=d; c+=d;
        return fract((a+b)*c);
    }
    private static float mix(float a,float b,float t) { return a+(b-a)*t; }
    private static float quintic(float t) { return t*t*t*(t*(t*6-15)+10); }
    static float luma(float[] c) { return c[0]*.2126f+c[1]*.7152f+c[2]*.0722f; }
    private static float clamp(float v) { return Math.max(0,Math.min(1,v)); }
    private static float fract(float v) { return v-(float)Math.floor(v); }
    private static float smooth(float a,float b,float x) { float t=clamp((x-a)/(b-a)); return t*t*(3-2*t); }
}
