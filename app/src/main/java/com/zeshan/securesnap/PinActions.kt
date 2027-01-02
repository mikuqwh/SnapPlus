package com.zeshan.securesnap

internal enum class PinAction(val title:String,val icon:PinGlyph){
    FIT("适应屏幕",PinGlyph.FIT),MINI("最小化",PinGlyph.MINI),CLOSE("关闭",PinGlyph.CLOSE),
    OPACITY("透明度调节",PinGlyph.SLIDE),DRAW("标注",PinGlyph.EDIT),CROP("裁剪贴图",PinGlyph.CROP),
    READ("适宽阅读",PinGlyph.LONG),DOCK("侧边收纳",PinGlyph.EDGE),LOCK("锁定位置",PinGlyph.LOCK),
    TOUCH("触摸穿透",PinGlyph.TOUCH),RESET("还原图片",PinGlyph.RESET),SHARE("分享原图",PinGlyph.SHARE),
    TOOLS("图片工具",PinGlyph.PHOTO),REGION("区域贴图",PinGlyph.CROP),LONG("长截屏",PinGlyph.LONG),
    EDIT("编辑原图",PinGlyph.EDIT),SAVE("另存原图",PinGlyph.SAVE);

    companion object{
        val defaults=listOf(FIT,MINI,CLOSE,OPACITY)
        fun parse(value:String?):List<PinAction> = value?.split(',')?.mapNotNull{key->
            entries.firstOrNull{it.name==key}
        }?.distinct()?.ifEmpty{defaults} ?: defaults
    }
}

internal enum class PinGlyph(val path:String){
    FIT("M3 9V4H8 M16 4H21V9 M21 15V20H16 M8 20H3V15"),
    MINI("M5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19V5Q3 3 5 3 M8 12H16"),
    CLOSE("M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12 M8.5 8.5L15.5 15.5 M15.5 8.5L8.5 15.5"),
    SLIDE("M2 7H12 M18 7H22 M12 4H18V10H12Z M2 17H6 M12 17H22 M6 14H12V20H6Z"),
    MORE("M4 12h.6 M11.7 12h.6 M19.4 12h.6"),
    BACK("M10 5L3 12L10 19 M3 12H21"),
    PIN("M7 3H17L16 11L20 15H4L8 11Z M12 15V22"),
    CROP("M6 2V18H22 M2 6H18V22"),
    LOCK("M5 10H19V21H5Z M8 10V7A4 4 0 0 1 16 7V10 M12 14V17"),
    UNLOCK("M5 10H19V21H5Z M8 10V7A4 4 0 0 1 16 7 M12 14V17"),
    EDGE("M19 3H22V21H19Z M2 12H15 M10 7L15 12L10 17"),
    TOUCH("M8 12V5A2 2 0 0 1 12 5V10L18 12Q21 13 19 18L18 21H9L3 14Q2 11 5 12L8 14Z"),
    RESET("M3 4V10H9 M3 10A9 9 0 1 1 5 18"),
    LONG("M5 2H19V22H5Z M12 6V18 M9 9L12 6L15 9 M9 15L12 18L15 15"),
    SHARE("M12 14V2 M7 7L12 2L17 7 M5 10H3V21H21V10H19"),
    PHOTO("M3 4H21V20H3Z M3 17L9 11L14 16L17 13L21 17 M15 8H16"),
    EDIT("M3 21L4 16L17 3L21 7L8 20Z M14 6L18 10"),
    SAVE("M12 2V15 M7 10L12 15L17 10 M3 15V21H21V15")
}
