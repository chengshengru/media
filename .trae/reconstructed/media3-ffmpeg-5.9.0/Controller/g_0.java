    public final void g(boolean z) {
        final p51 p51Var;
        if (c()) {
            oy0 oy0Var = this.a;
            if (oy0Var.t0() == 1) {
                p51Var = null;
            } else {
                oy0Var.G2();
                p51 p51Var2 = oy0Var.e0;
                m41 m41VarListIterator = oy0Var.w0().a.listIterator(0);
                p51Var = null;
                loop0: while (m41VarListIterator.hasNext()) {
                    p84 p84Var = (p84) m41VarListIterator.next();
                    if (p84Var.b.c == 2 && p84Var.b()) {
                        for (int i = 0; i < p84Var.a; i++) {
                            if (p84Var.e[i]) {
                                p51 p51VarA = p84Var.a(i);
                                if (p51VarA.equals(p51Var2)) {
                                    p51Var = p51VarA;
                                    break loop0;
                                } else if (p51Var == null) {
                                    p51Var = p51VarA;
                                }
                            }
                        }
                    }
                }
            }
            if (z || !Objects.equals(p51Var, this.g)) {
                this.j++;
                z13 z13Var = this.h;
                if (z13Var != null) {
                    z13Var.a();
                    this.h = null;
                }
                this.g = p51Var;
                this.i = FormatSupport.c;
                if (p51Var == null) {
                    return;
                }
                final int i2 = this.j;
                y13 y13Var = new y13() { // from class: androidx.media3.decoder.ffmpeg.a
                    @Override // defpackage.y13
                    public final void handleMessage(int i3, Object obj) {
                        FfmpegMotionInterpolationController ffmpegMotionInterpolationController = this.c;
                        p51 p51Var3 = p51Var;
                        FfmpegMotionInterpolationController.FormatSupport formatSupport = FfmpegMotionInterpolationController.FormatSupport.g;
                        try {
                            FfmpegMotionVideoRenderer ffmpegMotionVideoRenderer = (FfmpegMotionVideoRenderer) ffmpegMotionInterpolationController.c.get(0);
                            if (na3.c(ffmpegMotionVideoRenderer.b1(ffmpegMotionVideoRenderer.h, p51Var3), true)) {
                                formatSupport = FfmpegMotionInterpolationController.FormatSupport.h;
                            }
                        } catch (a62 e) {
                            in2.s0("FfmpegMotionController", "Unable to query motion decoder support", e);
                        }
                        ffmpegMotionInterpolationController.b.post(new k7((Object) ffmpegMotionInterpolationController, i2, (Object) formatSupport, (byte) 8));
                    }
                };
                oy0Var.G2();
                z13 z13VarU1 = oy0Var.U1(y13Var);
                z13VarU1.c();
                this.h = z13VarU1;
            }
        }
    }