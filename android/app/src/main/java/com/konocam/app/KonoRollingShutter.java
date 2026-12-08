package com.konocam.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Image-only calibration. Rejects the warp unless it also improves unseen frame pairs. */
final class KonoRollingShutter {
    static final int SAMPLE_EDGE = 384;
    static final float EDGE_LIMIT = .009f;
    private static final int SEARCH = 12, SIDE = SEARCH * 2 + 1;
    private static final long NOMINAL_FRAME_US = 33_333;
    private static final long CALIBRATION_US = 30_000_000;

    record Motion(float x, float y, float zoom, float roll) {
        static final Motion ZERO = new Motion(0, 0, 0, 0);
        float dx(float px, float py) { return x + zoom * px - roll * py; }
        float dy(float px, float py) { return y + roll * px + zoom * py; }
        Motion plus(Motion b) { return new Motion(x + b.x, y + b.y, zoom + b.zoom, roll + b.roll); }
        Motion scale(float gain) { return new Motion(x * gain, y * gain, zoom * gain, roll * gain); }
    }
    record Match(float px, float py, float qx, float qy) {}
    record Pair(long timeUs, long deltaUs, List<Match> matches, Motion motion) {}
    record Plan(int axis, float fraction, int width, int height, long[] timesUs, Motion[] velocities) {
        Motion at(long timeUs) {
            int hit = Arrays.binarySearch(timesUs, timeUs);
            if (hit >= 0) return velocities[hit];
            int hi = -hit - 1, lo = hi - 1;
            if (lo < 0) return velocities[0];
            if (hi == timesUs.length) return velocities[lo];
            long span = timesUs[hi] - timesUs[lo];
            if (span > 85_000) return Motion.ZERO;
            float mix = (timeUs - timesUs[lo]) / (float) span;
            return velocities[lo].scale(1 - mix).plus(velocities[hi].scale(mix));
        }
    }

    static final class Tracker {
        private final List<Pair> pairs = new ArrayList<>();
        private final Random random = new Random(7);
        private final float[] costs = new float[SIDE * SIDE];
        private final int[] template = new int[25];
        private int width, height;

        void sample(byte[] last, byte[] next, int width, int height, long timeUs, long deltaUs) {
            this.width = width;
            this.height = height;
            List<Match> matches = new ArrayList<>(48);
            if (deltaUs >= 10_000 && deltaUs <= 85_000) {
                int margin = SEARCH + 6;
                for (int gy = 0; gy < 6; gy++) for (int gx = 0; gx < 8; gx++) {
                    int x = margin + gx * (width - 2 * margin) / 8;
                    int y = margin + gy * (height - 2 * margin) / 6;
                    int corner = strongestCorner(last,width,x,y,(width - 2 * margin) / 8,(height - 2 * margin) / 6);
                    if(corner<0)continue;
                    Match match = match(last, next, width, height, corner%width, corner/width, costs, template);
                    if (match != null) matches.add(match);
                }
            }
            List<Match> inliers = inliers(matches);
            Motion motion = inliers.isEmpty() ? Motion.ZERO : fit(inliers);
            pairs.add(new Pair(timeUs, deltaUs, timeUs <= CALIBRATION_US ? inliers : List.of(), motion));
        }

        private List<Match> inliers(List<Match> matches) {
            if (matches.size() < 10) return List.of();
            Motion best = Motion.ZERO;
            int support = 0;
            for (int trial = 0; trial < 48; trial++) {
                Match a = matches.get(random.nextInt(matches.size())), b = matches.get(random.nextInt(matches.size()));
                if (Math.abs(a.px - b.px) + Math.abs(a.py - b.py) < Math.min(width, height) / 4f) continue;
                Motion m = fit(List.of(a, b));
                int n = 0;
                for (Match match : matches) if (near(match, m)) n++;
                if (n > support) { support = n; best = m; }
            }
            if (support < 9 || support * 2 < matches.size()) return List.of();
            List<Match> out = new ArrayList<>(support);
            for (Match match : matches) if (near(match, best)) out.add(match);
            return out;
        }

        Plan finish(BooleanSupplier cancelled) { return calibrate(pairs, width, height, cancelled); }
    }

    private static boolean near(Match p, Motion m) {
        float dx = p.qx - p.px - m.dx(p.px, p.py), dy = p.qy - p.py - m.dy(p.px, p.py);
        return dx * dx + dy * dy < 4.84f;
    }

    private static int strongestCorner(byte[] luma,int w,int x,int y,int cellW,int cellH) {
        int best=-1;
        float score=4200;
        for(int yy=y;yy<y+cellH;yy+=3)for(int xx=x;xx<x+cellW;xx+=3) {
            int a=0,b=0,c=0;
            for(int j=-2;j<=2;j+=2)for(int i=-2;i<=2;i+=2) {
                int k=(yy+j)*w+xx+i;
                int gx=(luma[k+1]&255)-(luma[k-1]&255),gy=(luma[k+w]&255)-(luma[k-w]&255);
                a+=gx*gx;b+=gy*gy;c+=gx*gy;
            }
            float value=(float)a*b-(float)c*c-.04f*(a+b)*(a+b);
            if(value>score){score=value;best=yy*w+xx;}
        }
        return best;
    }

    private static Match match(byte[] a, byte[] b, int w, int h, int x, int y, float[] costs,int[] template) {
        if (x < SEARCH + 5 || y < SEARCH + 5 || x >= w - SEARCH - 5 || y >= h - SEARCH - 5) return null;
        int sum=0, sq=0, n=0;
        for (int j = -4; j <= 4; j += 2) for (int i = -4; i <= 4; i += 2) {
            int value=a[(y+j)*w+x+i]&255;
            template[n++]=value;sum+=value;sq+=value*value;
        }
        int variance=sq*25-sum*sum;
        if(variance<8000)return null;
        float best=0;
        int bx=0,by=0,center=y*w+x;
        for(int dy=-SEARCH;dy<=SEARCH;dy+=2)for(int dx=-SEARCH;dx<=SEARCH;dx+=2) {
            float score=matchScore(b,w,center+dy*w+dx,template,sum,variance);
            costs[(dy+SEARCH)*SIDE+dx+SEARCH]=score;
            if(score>best){best=score;bx=dx;by=dy;}
        }
        if(best<.36f)return null;
        int coarseX=bx,coarseY=by;
        for(int dy=Math.max(-SEARCH,coarseY-2);dy<=Math.min(SEARCH,coarseY+2);dy++) {
            for(int dx=Math.max(-SEARCH,coarseX-2);dx<=Math.min(SEARCH,coarseX+2);dx++) {
                if(dx%2==0 && dy%2==0)continue;
                float score=matchScore(b,w,center+dy*w+dx,template,sum,variance);
                if(score>best){best=score;bx=dx;by=dy;}
            }
        }
        if(best<.60f || Math.abs(bx)==SEARCH || Math.abs(by)==SEARCH)return null;
        for(int dy=-SEARCH;dy<=SEARCH;dy+=2)for(int dx=-SEARCH;dx<=SEARCH;dx+=2) {
            if((Math.abs(bx-dx)>3 || Math.abs(by-dy)>3) && costs[(dy+SEARCH)*SIDE+dx+SEARCH] >= best*.94f)return null;
        }
        int k=center+by*w+bx;
        float px = x - (w - 1) * .5f, py = y - (h - 1) * .5f;
        return new Match(px,py,px+bx+refine(matchScore(b,w,k-1,template,sum,variance),best,
            matchScore(b,w,k+1,template,sum,variance)),py+by+refine(matchScore(b,w,k-w,template,sum,variance),best,
            matchScore(b,w,k+w,template,sum,variance)));
    }

    private static float matchScore(byte[] luma,int w,int k,int[] template,int sum,int variance) {
        int n=0,s=0,ss=0,dot=0;
        for(int j=-4;j<=4;j+=2)for(int i=-4;i<=4;i+=2) {
            int value=luma[k+j*w+i]&255;
            s+=value;ss+=value*value;dot+=template[n++]*value;
        }
        int cov=25*dot-sum*s, other=25*ss-s*s;
        return cov>0 && other>0 ? (float)cov*cov/((float)variance*other) : 0;
    }

    private static float refine(float l, float c, float r) {
        float curvature=2*c-l-r;
        return curvature>0 ? Math.max(-.5f,Math.min(.5f,(r-l)/(2*curvature))) : 0;
    }

    static Motion fit(List<Match> matches) {
        Stats s = new Stats();
        for (Match m : matches) s.add(m.px, m.py, m.qx, m.qy);
        double spread = s.spread();
        double zoom = spread > 0 ? s.dot() / spread : 0, roll = spread > 0 ? s.cross() / spread : 0;
        return new Motion((float)((s.sx - zoom * s.x + roll * s.y) / s.n),
            (float)((s.sy - zoom * s.y - roll * s.x) / s.n), (float)zoom, (float)roll);
    }

    private static final class Stats {
        double x,y,sx,sy,pp,dd,pd,cp;
        int n;
        void add(float px, float py, float qx, float qy) {
            float dx = qx - px, dy = qy - py;
            x += px; y += py; sx += dx; sy += dy;
            pp += px * px + py * py; dd += dx * dx + dy * dy;
            pd += px * dx + py * dy; cp += px * dy - py * dx;
            n++;
        }
        double spread() { return pp - (x * x + y * y) / n; }
        double dot() { return pd - (x * sx + y * sy) / n; }
        double cross() { return cp - (x * sy - y * sx) / n; }
        double residual() {
            double spread = spread();
            double error = dd - (sx * sx + sy * sy) / n;
            return spread > 0 ? Math.max(0, error - (dot() * dot() + cross() * cross()) / spread) : error;
        }
    }

    static Plan calibrate(List<Pair> pairs, int w, int h, BooleanSupplier cancelled) {
        if (pairs.size() < 25) return null;
        Motion[] velocity = new Motion[pairs.size() + 1];
        for (int i = 0; i < velocity.length; i++) {
            Motion before = rate(pairs, i - 1), after = rate(pairs, i);
            velocity[i] = before.plus(after).scale(.5f);
        }
        double train = score(pairs, velocity, w, h, 0, 0, 0), best = train;
        double held = score(pairs, velocity, w, h, 0, 0, 1);
        if (!Double.isFinite(train) || !Double.isFinite(held)) return null;
        int axis = 0;
        float fraction = 0;
        for (int a = 0; a < 2; a++) for (int step = -8; step <= 8; step++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            if (step == 0) continue;
            float f = step * .1f;
            double value = score(pairs, velocity, w, h, a, f, 0);
            if (value < best) { best = value; axis = a; fraction = f; }
        }
        double verified = score(pairs, velocity, w, h, axis, fraction, 1);
        if (train - best < Math.max(.025, train * .015) || held - verified < Math.max(.025, held * .015)) return null;
        long[] times = new long[velocity.length];
        times[0] = pairs.get(0).timeUs - pairs.get(0).deltaUs;
        for (int i = 0; i < pairs.size(); i++) times[i + 1] = pairs.get(i).timeUs;
        return new Plan(axis, fraction, w, h, times, velocity);
    }

    private static Motion rate(List<Pair> pairs, int i) {
        if (i < 0 || i >= pairs.size() || pairs.get(i).deltaUs < 10_000 || pairs.get(i).deltaUs > 85_000) return Motion.ZERO;
        Pair p = pairs.get(i);
        return p.motion.scale(NOMINAL_FRAME_US / (float) p.deltaUs);
    }

    private static double score(List<Pair> pairs, Motion[] velocity, int w, int h, int axis, float fraction, int split) {
        double residual = 0;
        int matches = 0;
        for (int i = 1; i + 1 < pairs.size(); i++) {
            Pair pair = pairs.get(i);
            if (pair.timeUs > CALIBRATION_US) break;
            if (pair.timeUs / 500_000 % 2 != split || pair.matches.isEmpty()
                || pairs.get(i - 1).matches.isEmpty() || pairs.get(i + 1).matches.isEmpty()) continue;
            Stats s = new Stats();
            Motion from = velocity[i], to = velocity[i + 1];
            for (Match m : pair.matches) {
                float u = fraction * (axis == 0 ? m.px / w : m.py / h);
                float v = fraction * (axis == 0 ? m.qx / w : m.qy / h);
                s.add(m.px - u * from.dx(m.px, m.py), m.py - u * from.dy(m.px, m.py),
                      m.qx - v * to.dx(m.qx, m.qy), m.qy - v * to.dy(m.qx, m.qy));
            }
            residual += s.residual();
            matches += s.n;
        }
        return matches >= 90 ? Math.sqrt(residual / matches) : Double.POSITIVE_INFINITY;
    }

    private KonoRollingShutter() {}
}
