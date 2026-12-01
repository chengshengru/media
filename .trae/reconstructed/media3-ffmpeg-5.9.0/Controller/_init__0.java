    public FfmpegMotionInterpolationController(oy0 oy0Var) {
        in2.s(Looper.myLooper() == oy0Var.z);
        la3[] la3VarArr = oy0Var.m;
        oy0Var.G2();
        in2.s(!oy0Var.L0);
        this.a = oy0Var;
        this.b = new Handler(oy0Var.z);
        this.c = new ArrayList();
        this.d = new ArrayList();
        this.e = new ArrayList();
        int i = 0;
        while (true) {
            oy0Var.G2();
            if (i >= la3VarArr.length) {
                break;
            }
            oy0Var.G2();
            la3 la3Var = la3VarArr[i];
            if (la3Var instanceof FfmpegMotionVideoRenderer) {
                FfmpegMotionVideoRenderer ffmpegMotionVideoRenderer = (FfmpegMotionVideoRenderer) la3Var;
                if (ffmpegMotionVideoRenderer.L1) {
                    this.c.add(ffmpegMotionVideoRenderer);
                }
            }
            oy0Var.G2();
            la3 la3Var2 = oy0Var.n[i];
            if (la3Var2 instanceof FfmpegMotionVideoRenderer) {
                FfmpegMotionVideoRenderer ffmpegMotionVideoRenderer2 = (FfmpegMotionVideoRenderer) la3Var2;
                if (ffmpegMotionVideoRenderer2.L1) {
                    this.c.add(ffmpegMotionVideoRenderer2);
                }
            }
            i++;
        }
        this.m = this.c.isEmpty() ? 0 : ((FfmpegMotionVideoRenderer) this.c.get(0)).F1.a.a;
        Iterator it = this.c.iterator();
        while (it.hasNext()) {
            in2.r("Renderer cadence settings disagree", ((int) ((float) ((FfmpegMotionVideoRenderer) it.next()).F1.a.a)) == this.m);
        }
        this.i = FormatSupport.c;
        q5 q5Var = new q5() { // from class: androidx.media3.decoder.ffmpeg.FfmpegMotionInterpolationController.1
            @Override // defpackage.q5
            public final void T(oy0 oy0Var2, bb2 bb2Var) {
                pd2 pd2Var;
                pd2 pd2Var2;
                boolean zH = bb2Var.h(1);
                if (!zH) {
                    if (!((q31) bb2Var.g).a(2, 1017, 26, 24, 4, 10)) {
                        return;
                    }
                }
                int iT0 = oy0Var2.t0();
                boolean z = iT0 == 1;
                FfmpegMotionInterpolationController ffmpegMotionInterpolationController = FfmpegMotionInterpolationController.this;
                if (zH || z) {
                    ffmpegMotionInterpolationController.k = false;
                }
                if (zH || z || iT0 == 4) {
                    ffmpegMotionInterpolationController.l = false;
                }
                if (!z && bb2Var.h(26)) {
                    p5 p5VarR = bb2Var.r(26);
                    if (p5VarR.c == p5VarR.g && ((pd2Var = p5VarR.d) == null || (pd2Var2 = p5VarR.h) == null || pd2Var.equals(pd2Var2))) {
                        ffmpegMotionInterpolationController.k = true;
                        if (ffmpegMotionInterpolationController.m == 0) {
                            oy0 oy0Var3 = ffmpegMotionInterpolationController.a;
                            eg4 eg4VarG = null;
                            if (oy0Var3 != null) {
                                oy0Var3.G2();
                                la3 la3VarV1 = oy0Var3.V1(2);
                                if (la3VarV1 instanceof dg4) {
                                    eg4VarG = ((FfmpegMotionVideoRenderer) ((dg4) la3VarV1)).g();
                                }
                            }
                            if (eg4VarG == null) {
                                ffmpegMotionInterpolationController.l = false;
                            }
                        }
                    }
                }
                if (ffmpegMotionInterpolationController.e.isEmpty()) {
                    return;
                }
                ffmpegMotionInterpolationController.g(zH);
                ffmpegMotionInterpolationController.d();
            }

            @Override // defpackage.q5
            public final void r0() {
                FfmpegMotionInterpolationController.this.e();
            }
        };
        this.f = q5Var;
        oy0Var.N1(q5Var);
    }