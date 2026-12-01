    public final void d() {
        ArrayList arrayList = this.e;
        for (Runnable runnable : new ArrayList(arrayList)) {
            if (!this.n && arrayList.contains(runnable)) {
                runnable.run();
            }
        }
    }