package com.konocam.app;

final class KonoNomoShader {
    private KonoNomoShader() {}

    static final String FRAGMENT = """
        precision highp float;
        varying vec2 vTexCoord;
        uniform sampler2D uImage;
        uniform sampler2D uOther;
        uniform sampler2D uTone;
        uniform int uKind;
        uniform float uUploaded;
        uniform vec4 uParams;
        uniform vec2 uSize;
        uniform vec2 uStep;
        uniform float uCenterWeight;
        uniform vec4 uKernel[6];

        vec4 source(vec2 p) {
            return texture2D(uImage, vec2(p.x, mix(1.0-p.y, p.y, uUploaded)));
        }
        vec4 other(vec2 p) {
            return texture2D(uOther, vec2(p.x, 1.0-p.y));
        }
        vec3 curve(vec3 x) {
            return vec3(texture2D(uTone, vec2((x.r*255.0+.5)/256.0,.5)).r,
                        texture2D(uTone, vec2((x.g*255.0+.5)/256.0,.5)).r,
                        texture2D(uTone, vec2((x.b*255.0+.5)/256.0,.5)).r);
        }
        vec2 atlasUv(float slice, vec3 color) {
            return vec2((mod(slice, 8.0)*32.0 + color.r*31.0 + .5)/256.0,
                (floor(slice/8.0)*32.0 + color.g*31.0 + .5)/128.0);
        }
        vec3 skyLut(vec3 color) {
            float slice = color.b*31.0;
            float low = floor(slice);
            vec3 a = texture2D(uOther, atlasUv(low, color)).rgb;
            vec3 b = texture2D(uOther, atlasUv(min(31.0,low+1.0), color)).rgb;
            return mix(a,b,fract(slice));
        }
        vec4 prism(vec2 p, vec2 d) {
            float radius = length(d);
            if (radius <= .075) return source(p);
            vec2 direction = vec2(-d.y,d.x)/radius;
            float spread = (radius-.075)*uParams.x*uParams.y;
            float distance = 3.0*spread;
            int taps = distance < .01 ? 4 : distance < .04 ? 8 : distance < .1 ? 16 : 32;
            vec3 sum = vec3(0.0);
            for (int i=0; i<32; ++i) {
                if (i >= taps) break;
                float t = float(i)/float(taps);
                float offset = (1.0+t)*(1.0+t)-2.3;
                vec3 rgb = source(p-direction*spread*offset).rgb;
                vec3 mask = t<.25 ? vec3(0,0,1) : t<.5 ? vec3(0,1,1) :
                            t<.75 ? vec3(1,1,0) : vec3(1,0,0);
                sum += rgb*mask;
            }
            return vec4(sum*(2.0/float(taps)), 1.0);
        }
        vec4 fisheye(vec2 d) {
            vec2 shape = uSize/min(uSize.x,uSize.y);
            vec2 lens = d*shape;
            float r = length(lens);
            if (r >= .5) return vec4(0,0,0,1);
            float eta = uParams.x;
            float depth = sqrt(max(0.0,1.0-4.0*r*r));
            float bend = sqrt(1.0-eta*eta*(1.0-depth*depth))-eta*depth;
            vec2 uv = lens*1.1*bend/(sqrt(1.0-eta*eta)*uParams.y);
            vec4 sharp = source(.5+uv);
            if (r <= .48) return sharp;
            vec4 edge = other(.5-uv)*.62+other(.5+uv)*.10;
            mat2 rot = mat2(.70710678,.70710678,-.70710678,.70710678);
            for (int i=1; i<=7; ++i) {
                uv = rot*uv;
                float w = i==4 ? 0.0 : (i==1 || i==7) ? .02 : (i==2 || i==6) ? .04 : .08;
                edge += other(.5+uv)*w;
            }
            vec2 dir = lens/r;
            float a = min(distance(dir,normalize(vec2(596,-439))),min(
                distance(dir,normalize(vec2(-393,-615))),distance(dir,normalize(vec2(-61,617)))));
            float b = min(distance(dir,normalize(vec2(713,-194))),min(
                distance(dir,normalize(vec2(265,-615))),distance(dir,normalize(vec2(-700,-296)))));
            float rim = .5*(1.0+sin((b-a)/(a+b)*1.57079633));
            float blend = clamp((r-(.485-.005*rim))/max(.005*rim,.000001),0.0,1.0);
            return vec4(mix(sharp.rgb,edge.rgb*(.5+.3*rim),blend)*clamp((.5-r)/.01,0.0,1.0),1.0);
        }
        void main() {
            vec2 p = vTexCoord;
            vec2 d = p-.5;
            vec4 base = source(p);
            if (uKind == 1) {
                gl_FragColor = prism(p,d);
            } else if (uKind == 2) {
                float k1 = uParams.x, k2 = uParams.y;
                float r2 = 4.0*dot(d,d);
                float scale = abs(k1)<1.0 ? 1.0-abs(k1) : 1.0/(k1+1.0);
                float corner = .5*(1.0+scale*(1.0+2.0*k1+4.0*k2));
                gl_FragColor = abs(corner)<.000001 ? base :
                    source(.5+d*scale*(1.0+k1*r2+k2*r2*r2)/corner);
            } else if (uKind == 3) {
                vec4 result = base*uCenterWeight;
                for (int i=0; i<6; ++i) {
                    vec4 pair = uKernel[i];
                    if (pair.y == 0.0) break;
                    vec2 offset = uStep*pair.x;
                    result += (source(p+offset)+source(p-offset))*pair.y;
                    if (pair.w == 0.0) break;
                    offset = uStep*pair.z;
                    result += (source(p+offset)+source(p-offset))*pair.w;
                }
                gl_FragColor = result;
            } else if (uKind == 4) {
                gl_FragColor = mix(base, other(p), smoothstep(-.3,0.0,length(d)));
            } else if (uKind == 5) {
                vec4 soft = other(p);
                gl_FragColor = uParams.x >= 0.0 ? mix(base, soft, uParams.x)
                    : vec4(base.rgb*base.rgb+2.0*soft.rgb*base.rgb*(1.0-base.rgb),base.a);
            } else if (uKind == 6) {
                gl_FragColor = fisheye(d);
            } else if (uKind == 7) {
                vec3 tint = uParams.yzw;
                gl_FragColor = vec4(mix(base.rgb, (1.0-2.0*tint)*base.rgb*base.rgb+2.0*tint*base.rgb,uParams.x), base.a);
            } else if (uKind == 8 || uKind == 13) {
                gl_FragColor = vec4(curve(base.rgb),base.a);
            } else if (uKind == 9) {
                vec3 blur = other(p).rgb;
                vec3 haze = curve(blur);
                float gray = dot(haze,vec3(.2126,.7152,.0722));
                haze = mix(haze,vec3(gray),.2*uParams.x);
                gl_FragColor = vec4(1.0-(1.0-haze)*(1.0-base.rgb*.3*uParams.x),base.a);
            } else if (uKind == 10) {
                gl_FragColor = vec4(mix(base.rgb,skyLut(base.rgb),uParams.x),base.a);
            } else if (uKind == 11) {
                float depth = smoothstep(.19,.62,length(d*uSize/min(uSize.x,uSize.y)));
                if (depth == 0.0) {
                    gl_FragColor = base;
                    return;
                }
                vec2 radial = d / max(length(d),.0001);
                vec2 tangent = vec2(-radial.y,radial.x);
                vec3 sum = base.rgb;
                float total = 1.0;
                for (int i=0; i<16; ++i) {
                    float angle = float(i)*2.39996323;
                    float radius = sqrt((float(i)+.5)/16.0)*.023*depth;
                    vec2 offset = radius*(radial*cos(angle)*.55+tangent*sin(angle));
                    vec3 c = source(p+offset*max(uSize.x,uSize.y)/uSize).rgb;
                    float weight = pow(.1+dot(c,vec3(.299,.587,.114)),3.0)+.1;
                    sum += c*weight;
                    total += weight;
                }
                gl_FragColor = vec4(mix(base.rgb,sum/total,depth),base.a);
            } else if (uKind == 12) {
                vec3 streak = vec3(0.0);
                for (int i=1; i<=6; ++i) {
                    vec2 offset = vec2(float(i)*.036,0.0);
                    vec3 glow = max(max(source(p-offset).rgb,source(p+offset).rgb)-.78,vec3(0.0));
                    streak += glow/float(i);
                }
                gl_FragColor = vec4(base.rgb+streak*uParams.x*.21,base.a);
            } else if (uKind == 14) {
                gl_FragColor = source(.5+d/uParams.x);
            } else {
                gl_FragColor = base;
            }
        }
        """;
}
