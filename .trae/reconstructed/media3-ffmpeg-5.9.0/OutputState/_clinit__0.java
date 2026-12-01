.method static constructor <clinit>()V
    .registers 6

    .line 1
    new-instance v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 2
    .line 3
    const-string v1, "OFF"

    .line 4
    .line 5
    const/4 v2, 0x0

    .line 6
    invoke-direct {v0, v1, v2}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 7
    .line 8
    .line 9
    sput-object v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;->c:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 10
    .line 11
    new-instance v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 12
    .line 13
    const-string v2, "SWITCHING"

    .line 14
    .line 15
    const/4 v3, 0x1

    .line 16
    invoke-direct {v1, v2, v3}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 17
    .line 18
    .line 19
    sput-object v1, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;->g:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 20
    .line 21
    new-instance v2, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 22
    .line 23
    const-string v3, "ACTIVE"

    .line 24
    .line 25
    const/4 v4, 0x2

    .line 26
    invoke-direct {v2, v3, v4}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 27
    .line 28
    .line 29
    sput-object v2, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;->h:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 30
    .line 31
    new-instance v3, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 32
    .line 33
    const-string v4, "INACTIVE"

    .line 34
    .line 35
    const/4 v5, 0x3

    .line 36
    invoke-direct {v3, v4, v5}, Ljava/lang/Enum;-><init>(Ljava/lang/String;I)V

    .line 37
    .line 38
    .line 39
    sput-object v3, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;->i:Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 40
    .line 41
    filled-new-array {v0, v1, v2, v3}, [Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 42
    .line 43
    .line 44
    move-result-object v0

    .line 45
    sput-object v0, Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;->j:[Landroidx/media3/decoder/ffmpeg/FfmpegMotionInterpolationController$OutputState;

    .line 46
    .line 47
    return-void
.end method