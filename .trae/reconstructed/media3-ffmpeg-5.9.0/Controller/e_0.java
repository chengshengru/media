    public final void e() {
        h();
        if (this.n) {
            return;
        }
        this.n = true;
        oy0 oy0Var = this.a;
        oy0Var.G2();
        if (!oy0Var.L0) {
            oy0Var.k2(this.f);
        }
        this.j++;
        z13 z13Var = this.h;
        if (z13Var != null) {
            z13Var.a();
            this.h = null;
        }
        ArrayList<Update> arrayList = this.d;
        for (Update update : arrayList) {
            z13 z13Var2 = update.d;
            z13Var2.getClass();
            z13Var2.a();
            update.c.cancel(false);
        }
        arrayList.clear();
        this.e.clear();
    }