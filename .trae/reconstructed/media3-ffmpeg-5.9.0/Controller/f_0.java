    /* JADX WARN: Code duplicated, block: B:20:0x0046  */
    public final mv1 f(int i) {
        boolean z;
        h();
        byte b = 0;
        in2.j(i >= 0 && i <= 240);
        if (!c()) {
            IllegalStateException illegalStateException = new IllegalStateException("Runtime motion cadence updates unavailable");
            ck1 ck1Var = new ck1();
            ck1Var.v(illegalStateException);
            return ck1Var;
        }
        oy0 oy0Var = this.a;
        if (i == 0) {
            eg4 eg4VarG = null;
            if (oy0Var != null) {
                oy0Var.G2();
                la3 la3VarV1 = oy0Var.V1(2);
                if (la3VarV1 instanceof dg4) {
                    eg4VarG = ((FfmpegMotionVideoRenderer) ((dg4) la3VarV1)).g();
                }
            }
            z = eg4VarG != null;
        }
        final Update update = new Update(i, z);
        y13 y13Var = new y13() { // from class: androidx.media3.decoder.ffmpeg.b
            @Override // defpackage.y13
            public final void handleMessage(int i2, Object obj) throws ix0 {
                FfmpegMotionInterpolationController ffmpegMotionInterpolationController = this.c;
                FfmpegMotionInterpolationController.Update update2 = update;
                ffmpegMotionInterpolationController.getClass();
                synchronized (update2) {
                    if (update2.c.isDone()) {
                        return;
                    }
                    update2.e = true;
                    byte b2 = 0;
                    try {
                        Iterator it = ffmpegMotionInterpolationController.c.iterator();
                        while (it.hasNext()) {
                            ((FfmpegMotionVideoRenderer) it.next()).handleMessage(FileTime.NANO100_TO_MILLI, Integer.valueOf(update2.a));
                        }
                        if (ffmpegMotionInterpolationController.b.post(new d(ffmpegMotionInterpolationController, update2, null, b2))) {
                            return;
                        }
                        update2.c.v(new IllegalStateException("Application looper exited"));
                    } catch (ix0 e) {
                        if (!ffmpegMotionInterpolationController.b.post(new d(ffmpegMotionInterpolationController, update2, e, b2))) {
                            update2.c.v(new IllegalStateException("Application looper exited"));
                        }
                        throw e;
                    }
                }
            }
        };
        oy0Var.G2();
        z13 z13VarU1 = oy0Var.U1(y13Var);
        update.d = z13VarU1;
        this.d.add(update);
        c cVar = new c(this, update, b);
        sl0 sl0Var = sl0.c;
        wj3 wj3Var = update.c;
        wj3Var.f(cVar, sl0Var);
        z13VarU1.c();
        d();
        return wj3Var;
    }