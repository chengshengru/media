.method static constructor <clinit>()V
    .registers 5

    .line 1
    new-instance v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 2
    .line 3
    const-string v1, "UNKNOWN"

    .line 4
    .line 5
    const/4 v2, 0x0

    .line 6
    invoke-direct {v0, v1, v2}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 7
    .line 8
    .line 9
    sput-object v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;->c:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 10
    .line 11
    new-instance v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 12
    .line 13
    const-string v2, "UNSUPPORTED"

    .line 14
    .line 15
    const/4 v3, 0x1

    .line 16
    invoke-direct {v1, v2, v3}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 17
    .line 18
    .line 19
    sput-object v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;->g:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 20
    .line 21
    new-instance v2, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 22
    .line 23
    const-string v3, "SUPPORTED"

    .line 24
    .line 25
    const/4 v4, 0x2

    .line 26
    invoke-direct {v2, v3, v4}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 27
    .line 28
    .line 29
    sput-object v2, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;->h:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 30
    .line 31
    filled-new-array {v0, v1, v2}, [Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 32
    .line 33
    .line 34
    move-result-object v0

    .line 35
    sput-object v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;->i:[Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$FormatSupport;

    .line 36
    .line 37
    return-void
.end method