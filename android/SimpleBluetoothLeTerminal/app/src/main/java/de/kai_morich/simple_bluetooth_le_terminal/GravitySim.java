package de.kai_morich.simple_bluetooth_le_terminal;

/**
 * 手机端粒子流体重力模拟（4 列 × 2 排盒子）+ 等高线调色板。
 * 几十颗“水珠”受重力运动、互相挤开、撞壁反弹（倾斜流动、摇动飞溅）。
 * 每颗灯算一个“水位 level(0~255)”=重力深度×0.75 + 局部密度×0.25：
 *   level 低 = 浅处(上) = 暗冷色；level 高 = 深处(下) = 亮暖色。倾斜越大 level 分布越拉开。
 * App renders final 8 LED colors and sends them to FPGA as AA 12 RGB pixels.
 *
 * 网格→链路：上排 列0..3=链路4,5,6,7；下排 列0..3=链路3,2,1,0
 */
public class GravitySim {

    private static final int COLS = 4, ROWS = 2;
    private static final int N = 44;
    private static final float G = 26f, DT = 0.032f, DRAG = 0.985f, REST = 0.38f, RAD = 0.46f;

    private final float[] px = new float[N], py = new float[N];
    private final float[] vx = new float[N], vy = new float[N];
    private final int[] outColors = new int[8];
    private final int[] outLevels = new int[8];
    private boolean inited = false;

    public GravitySim() { reset(); }

    public void reset() {
        long seed = 0x9E3779B97F4A7C15L;
        for (int i = 0; i < N; i++) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float rx = ((seed >>> 33) & 0xFFFF) / 65535f;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float ry = ((seed >>> 33) & 0xFFFF) / 65535f;
            px[i] = 0.2f + rx * (COLS - 0.4f);
            py[i] = 0.2f + ry * (ROWS - 0.4f);
            vx[i] = 0f; vy[i] = 0f;
        }
        inited = true;
    }

    /** 推进一帧。gnx,gny 归一化重力方向(-1..1)，gny>0 向下(下排) */
    public void step(float gnx, float gny) {
        if (!inited) reset();
        float ax = gnx * G, ay = gny * G;
        for (int i = 0; i < N; i++) { vx[i] += ax * DT; vy[i] += ay * DT; }

        for (int i = 0; i < N; i++) {
            for (int j = i + 1; j < N; j++) {
                float dx = px[j]-px[i], dy = py[j]-py[i];
                float d2 = dx*dx + dy*dy;
                if (d2 < RAD*RAD && d2 > 1e-5f) {
                    float d = (float)Math.sqrt(d2);
                    float ov = (RAD - d) * 0.5f, nx = dx/d, ny = dy/d;
                    px[i]-=nx*ov; py[i]-=ny*ov; px[j]+=nx*ov; py[j]+=ny*ov;
                    float rel = (vx[j]-vx[i])*nx + (vy[j]-vy[i])*ny;
                    if (rel < 0) { float imp = rel*0.5f; vx[i]+=imp*nx; vy[i]+=imp*ny; vx[j]-=imp*nx; vy[j]-=imp*ny; }
                }
            }
        }
        for (int i = 0; i < N; i++) {
            vx[i]*=DRAG; vy[i]*=DRAG;
            px[i]+=vx[i]*DT; py[i]+=vy[i]*DT;
            if (px[i]<0){px[i]=0;vx[i]=-vx[i]*REST;} if (px[i]>COLS){px[i]=COLS;vx[i]=-vx[i]*REST;}
            if (py[i]<0){py[i]=0;vy[i]=-vy[i]*REST;} if (py[i]>ROWS){py[i]=ROWS;vy[i]=-vy[i]*REST;}
        }
    }

    /** 计算每颗灯的 level + 颜色（预览用）。gnx,gny 为归一化重力方向 */
    public int[] render(float gnx, float gny, int globalBright) {
        float[] dens = new float[8];
        for (int i = 0; i < N; i++) {
            int col = (int)px[i]; if (col>3) col=3; if (col<0) col=0;
            int row = (py[i] < 1f) ? 0 : 1;
            dens[chainIndex(col,row)] += 1f;
        }
        float maxd = 1f; for (float d : dens) if (d>maxd) maxd=d;

        for (int idx = 0; idx < 8; idx++) {
            int col, row;
            if (idx >= 4) { col = idx-4; row = 0; } else { col = 3-idx; row = 1; }
            int px2 = 2*col-3, py2 = 2*row-1;
            float proj = px2*gnx + py2*gny;            // 重力方向投影，随倾斜放大
            float depth = 0.5f + proj/8f;              // 0..1（倾斜越大越拉开）
            if (depth<0) depth=0; if (depth>1) depth=1;
            float level = depth*0.75f + (dens[idx]/maxd)*0.25f;
            if (level<0) level=0; if (level>1) level=1;
            int t = (int)(level*255);
            outLevels[idx] = t;
            outColors[idx] = applyBright(palette(t), globalBright);
        }
        return outColors;
    }

    // ===== 等高线调色板（与 FPGA 同公式）：t 0..255 → 暗冷(浅) → 亮暖(深) =====
    public static int palette(int t) {
        if (t<0) t=0; if (t>255) t=255;
        int r = clamp((t-96)*2);
        int g = clamp(t<128 ? t*2 : (255-t)*2);
        int b = clamp((128-t)*2);
        int vb = 40 + (t*215)/255;                 // 浅处暗、深处亮
        r = (r*vb)/255; g = (g*vb)/255; b = (b*vb)/255;
        return 0xFF000000 | (r<<16) | (g<<8) | b;
    }

    private static int applyBright(int color, int glob) {
        int r = ((color>>16)&0xFF)*glob/255;
        int g = ((color>>8)&0xFF)*glob/255;
        int b = (color&0xFF)*glob/255;
        return 0xFF000000 | (r<<16) | (g<<8) | b;
    }

    private static int chainIndex(int col, int row) { return (row==0) ? (4+col) : (3-col); }
    private static int clamp(int v) { return v<0?0:(v>255?255:v); }
}
