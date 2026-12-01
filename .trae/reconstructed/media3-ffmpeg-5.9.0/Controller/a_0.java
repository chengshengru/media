.method public final a()Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;
    .registers 7

    .line 1
    sget-object v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;->g:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 2
    .line 3
    invoke-virtual {p0}, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->h()V

    .line 4
    .line 5
    .line 6
    invoke-virtual {p0}, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->c()Z

    .line 7
    .line 8
    .line 9
    move-result v1

    .line 10
    if-eqz v1, :cond_46

    .line 11
    .line 12
    iget-object v1, p0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->a:Loy0;

    .line 13
    .line 14
    invoke-virtual {v1}, Loy0;->G2()V

    .line 15
    .line 16
    .line 17
    iget-object v1, v1, Loy0;->S0:Lcz2;

    .line 18
    .line 19
    iget-object v1, v1, Lcz2;->i:Lm84;

    .line 20
    .line 21
    iget-object v1, v1, Lm84;->g:Ljava/lang/Object;

    .line 22
    .line 23
    check-cast v1, [Lpa3;

    .line 24
    .line 25
    array-length v2, v1

    .line 26
    const/4 v3, 0x0

    .line 27
    move v4, v3

    .line 28
    :goto_1b
    if-ge v4, v2, :cond_28

    .line 29
    .line 30
    aget-object v5, v1, v4

    .line 31
    .line 32
    if-eqz v5, :cond_25

    .line 33
    .line 34
    iget-boolean v5, v5, Lpa3;->b:Z

    .line 35
    .line 36
    if-nez v5, :cond_46

    .line 37
    .line 38
    :cond_25
    add-int/lit8 v4, v4, 0x1

    .line 39
    .line 40
    goto :goto_1b

    .line 41
    :cond_28
    invoke-virtual {p0, v3}, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->g(Z)V

    .line 42
    .line 43
    .line 44
    iget-object v1, p0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->g:Lp51;

    .line 45
    .line 46
    if-eqz v1, :cond_43

    .line 47
    .line 48
    iget-object v1, p0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->c:Ljava/util/ArrayList;

    .line 49
    .line 50
    invoke-virtual {v1, v3}, Ljava/util/ArrayList;->get(I)Ljava/lang/Object;

    .line 51
    .line 52
    .line 53
    move-result-object v1

    .line 54
    check-cast v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionVideoRenderer;

    .line 55
    .line 56
    iget-object v2, p0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->g:Lp51;

    .line 57
    .line 58
    iget-object v1, v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionVideoRenderer;->G1:Landroidx/media3/decoder/ffmpeg/FfmpegMotionVideoRenderer;

    .line 59
    .line 60
    iget-object v1, v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionVideoRenderer;->H1:Lcl1;

    .line 61
    .line 62
    invoke-virtual {v1, v2}, Lik1;->contains(Ljava/lang/Object;)Z

    .line 63
    .line 64
    .line 65
    move-result v1

    .line 66
    if-nez v1, :cond_46

    .line 67
    .line 68
    :cond_43
    iget-object p0, p0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController;->i:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 69
    .line 70
    return-object p0

    .line 71
    :cond_46
    return-object v0
.end method