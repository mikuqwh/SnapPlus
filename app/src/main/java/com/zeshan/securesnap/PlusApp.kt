package com.zeshan.securesnap

import android.app.Activity
import android.app.StatusBarManager
import android.content.*
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

private fun Context.tell(s:String) = Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
private fun Activity.addTile(watch:Boolean,pin:Boolean=false){
    val title=if(pin)"自定义贴图" else if(watch)"智能监听" else "SnapPlus"
    val manual="请下拉控制中心，编辑磁贴并添加「$title」"
    if(Build.VERSION.SDK_INT<33) return tell(manual)
    val service=if(pin)PinTileService::class.java else if(watch)WatcherTileService::class.java else SnapTileService::class.java
    runCatching {
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this,service),title, Icon.createWithResource(this,if(pin)R.drawable.ic_pin_photo else if(watch)R.drawable.ic_watch else R.drawable.ic_plus_capture),mainExecutor
        ){ code -> tell(when(code){
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "已添加「$title」"
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "已在控制中心添加"
            else -> manual
        }) }
    }.onFailure { tell(manual) }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlusApp(refreshKey:Int,theme:ThemeMode,onTheme:(ThemeMode)->Unit,onChanged:()->Unit){
    val a=LocalContext.current as Activity
    val p=PlusPrefs.prefs(a)
    var mode by remember(refreshKey){mutableStateOf(CaptureMode.get(a))}
    var modePicker by rememberSaveable { mutableStateOf(false) }
    if(modePicker)ModeSheet(mode,{modePicker=false}){mode=it;it.save(a);modePicker=false}
    val pager=rememberPagerState(pageCount={4})
    val scope=rememberCoroutineScope()
    val tabs=listOf("首页","快捷","图库","设置")
    val names=listOf("SnapPlus","快捷操作","我的图库","设置")
    val icons=listOf(Art.Dash,Art.Bolt,Art.Photo,Art.Tune)
    val page=pager.currentPage
    var powerPage by rememberSaveable {mutableStateOf(false)}
    val live=resumedNow()
    val flags=batteryFlags(live)
    var policy by remember{mutableStateOf(PowerPrefs.read(a))}
    val galleryLive=page==2 && live && !powerPage
    val shots=rememberCaptureItems(a,galleryLive)
    LaunchedEffect(live,policy.dropCache){
        if(!live && policy.dropCache)Thumbs.release()
    }
    var viewer by rememberSaveable{mutableStateOf<Int?>(null)}
    var help by rememberSaveable{mutableStateOf(false)}
    var pending by rememberSaveable{mutableStateOf(false)}
    var ask by rememberSaveable{mutableStateOf(false)}
    var delayIndex by rememberSaveable{mutableIntStateOf(p.getInt("delay",0))}
    var orbSize by rememberSaveable{mutableIntStateOf(listOf(44,52,62).indexOf(p.getInt("size",52)).coerceAtLeast(0))}
    var alpha by rememberSaveable{mutableFloatStateOf(p.getFloat("opacity",.88f))}
    var vibrate by rememberSaveable{mutableStateOf(p.getBoolean("vibrate",true))}
    var expressive by rememberSaveable { mutableStateOf(p.getBoolean("expressive",true)) }
    val animate=expressive && android.animation.ValueAnimator.areAnimatorsEnabled()
    val motion=animate && !powerPage && live && !(policy.reduceMotion && (flags.saver || flags.low))
    val state=remember(refreshKey,HelperAccess.method,LogcatWatcher.state){SnapClient.status()}
    val ready=state==SnapClient.Status.Ready
    val watching=LogcatWatcher.state==LogcatWatcher.State.Active
    val want=LogcatWatcher.isEnabled(a)
    val orb=OrbService.active
    val allowed=remember(refreshKey){Settings.canDrawOverlays(a)}
    var preview by rememberSaveable{mutableStateOf(p.getBoolean("preview",true))}
    var pinMenu by rememberSaveable{mutableStateOf(false)}
    var selectPart by rememberSaveable{mutableStateOf(false)}
    val picker=androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ){uri->
        if(uri!=null){if(selectPart)RegionPin.start(a,uri) else PicturePin.pin(a,uri)}
        selectPart=false
    }
    fun openPermission(){
        runCatching{a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.packageName)))}
            .onFailure{a.tell("请在系统设置中允许 SnapPlus 悬浮窗权限")}
    }
    fun pick(part:Boolean=false){
        selectPart=part
        if(!allowed){a.tell("请先允许悬浮窗，再从相册选图");openPermission();return}
        picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun region(){
        pinMenu=false
        when{
            !Settings.canDrawOverlays(a) -> {a.tell("请先允许显示悬浮窗");openPermission()}
            !ready -> a.tell("请先连接截图服务")
            LongScroll.running || RegionPin.active -> a.tell("请先结束上次操作")
            a.moveTaskToBack(true) -> RegionPin.start(a)
            else -> a.tell("无法返回上一屏，请从截图小窗长按贴图")
        }
    }
    if(pinMenu)PinMenu({pinMenu=false},::region){part->pinMenu=false;pick(part)}
    fun flipPreview(){
        preview=if(allowed)!preview else true
        p.edit().putBoolean("preview",preview).apply()
        if(!allowed){a.tell("请允许 SnapPlus 显示悬浮窗");openPermission()}
    }
    val authority=if(HelperAccess.method==HelperAccess.Method.Own)"内置助手" else if(runCatching {a.packageManager.getPackageInfo("com.hamondev.shevery",0)}.isSuccess)"Shevery" else "Shizuku"
    val dest=if(CaptureStore.mode(a)==CaptureStore.Mode.Gallery)"系统相册" else "应用私有"
    fun go(i:Int){ scope.launch { pager.animateScrollToPage(i,animationSpec=tween(340,easing=FastOutSlowInEasing)) } }
    fun permit(){
        runCatching {
            if(state==SnapClient.Status.NeedsPermission && HelperAccess.method==HelperAccess.Method.Shizuku)
                HelperAccess.requestPermission()
            else if(!ready) a.startActivity(HelperAccess.fixIntent(a))
            else go(3)
        }.onFailure {go(3);a.tell("请在设置里选择授权方式")}
    }
    fun notifyPermission(){
        if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED &&
            !p.getBoolean("asked",false)){
            p.edit().putBoolean("asked",true).apply()
            a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),5)
        }
    }
    fun watch(){
        if(want){LogcatWatcher.stop(a);onChanged()}
        else if(!ready)permit()
        else {notifyPermission();LogcatWatcher.start(a);onChanged()}
    }
    fun bubble(){
        when {
            orb -> OrbService.set(a,false)
            !Settings.canDrawOverlays(a) -> ask=true
            else -> { notifyPermission();OrbService.set(a,true) }
        }
    }
    LaunchedEffect(refreshKey,ready){
        if(pending && Settings.canDrawOverlays(a)){pending=false;OrbService.set(a,true)}
        if(orb && !Settings.canDrawOverlays(a)) OrbService.set(a,false)
    }
    if(ask) AlertDialog(onDismissRequest={ask=false},title={Text("允许悬浮窗")},text={Text("请在系统设置中找到 SnapPlus，允许显示在其他应用上层。返回后会显示悬浮球，长按即可关闭。")},
        confirmButton={TextButton(onClick={
            ask=false;pending=true
            runCatching{a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.packageName)))}
                .onFailure{pending=false;a.tell("请在系统设置中搜索悬浮窗")}
        }){Text("去设置")}},dismissButton={TextButton(onClick={ask=false}){Text("取消")}})
    BackHandler(page!=0 && !powerPage){go(0)}
    if(help)HelpDialog(Build.VERSION.SDK_INT<34){help=false}
    Box(Modifier.fillMaxSize().background(palette.background).systemBarsPadding().displayCutoutPadding(),contentAlignment=Alignment.TopCenter){
        Box(Modifier.fillMaxHeight().widthIn(max=600.dp).fillMaxWidth()){
            Column {
                Row(Modifier.fillMaxWidth().height(66.dp).padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically){
                    AnimatedContent(page,transitionSpec={
                        (slideInVertically(tween(210)){it/3}+fadeIn(tween(240))) togetherWith
                            (slideOutVertically(tween(160)){-it/3}+fadeOut(tween(130)))
                    },label="pageTitle",modifier=Modifier.weight(1f)){ i ->
                        Text(names[i],fontSize=25.sp,fontWeight=FontWeight.Bold,color=palette.onSurface)
                    }
                    val settings=page==0
                    if(settings){
                        FilledTonalButton(onClick={pinMenu=true},contentPadding=PaddingValues(horizontal=14.dp),
                            modifier=Modifier.height(46.dp)){
                            Glyph(Art.Photo,18,palette.onSecondaryContainer)
                            Spacer(Modifier.width(6.dp))
                            Text("贴图",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Box(Modifier.size(46.dp).clip(CircleShape).background(palette.surface)
                        .semantics{contentDescription=if(settings)"快捷设置" else "使用说明"}
                        .press("打开"){if(settings)go(3) else help=true},contentAlignment=Alignment.Center){
                        Glyph(if(settings)Art.Tune else Art.Info,23,palette.onSurface)
                    }
                }
                HorizontalPager(state=pager,verticalAlignment=Alignment.Top,modifier=Modifier.weight(1f)){ i ->
                    val mod=Modifier.fillMaxSize().graphicsLayer{
                        val f=abs((pager.currentPage-i)+pager.currentPageOffsetFraction).coerceIn(0f,1f)
                        this.alpha=1f-.32f*f
                        scaleY=1f-.035f*f
                    }
                    Box(mod){
                        if(i==3) SettingsScreen(refreshKey,theme,onTheme,onChanged,{powerPage=true}){go(0)}
                        else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp)
                            .padding(top=6.dp,bottom=112.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                            when(i){
                                0 -> {
                                    StatusPanel(watching,want,ready,state,authority,dest,::watch,::permit,motion && page==0 && !pinMenu && !help && !ask && !modePicker)
                                    Numbers()
                                    Panel(pad=16) {
                                        LineTitle(Art.Timer,"手动截图")
                                        Spacer(Modifier.height(10.dp))
                                        Choice(listOf(Art.Bolt to "立即", Art.Timer to "3 秒",Art.Timer to "5 秒"),delayIndex){
                                            delayIndex=it;p.edit().putInt("delay",it).apply()
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        val left=SnapClient.countdown
                                        Button(onClick={
                                            when {
                                                left!=null -> SnapClient.cancelSnapLater()
                                                !ready -> permit()
                                                else -> {
                                                    val t=listOf(0,3,5)[delayIndex]
                                                    if(t==0) {
                                                        if(a.moveTaskToBack(true))Take.now(a,"home",460)
                                                        else a.tell("请从磁贴或悬浮球截图")
                                                    } else SnapClient.snapLater(a,t)
                                                }
                                            }
                                        },modifier=Modifier.fillMaxWidth().height(48.dp)){
                                            Glyph(Art.Scan,20,palette.onPrimary)
                                            Spacer(Modifier.width(8.dp))
                                            Text(when{
                                                left!=null -> "取消倒计时 · $left 秒"
                                                !ready -> "连接 $authority"
                                                delayIndex==0 -> "返回上一屏并截图"
                                                else -> "开始倒计时"
                                            },fontWeight=FontWeight.Bold,fontSize=15.sp)
                                        }
                                    }
                                    Panel(pad=15){Entry(Art.Photo,"截图小窗",if(!allowed)"点按允许悬浮窗，截图后可贴图" else "预览 7 秒，拖动或点贴图保留",allowed && preview,::flipPreview)}
                                    Panel(pad=15){Entry(Art.Bubble,"截图悬浮球",if(orb)"轻点截图，长按关闭" else "在任意页面快速截图",orb,::bubble)}
                                    Panel(pad=15){Entry(Art.Dash,"控制中心","默认"+mode.title+" · 添加或切换磁贴"){go(1)}}
                                }
                                1 -> {
                                    Panel(pad=16){
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                            Column(Modifier.weight(1f)){
                                                LineTitle(Art.Dash,"控制中心")
                                                Spacer(Modifier.height(5.dp))
                                                Text("点按执行，长按切换",fontSize=12.sp,color=palette.onSurfaceVariant)
                                            }
                                            ModeButton(mode){modePicker=true}
                                        }
                                        Spacer(Modifier.height(14.dp))
                                        Button(onClick={a.addTile(false)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                                            Glyph(Art.Add,18,palette.onPrimary)
                                            Spacer(Modifier.width(6.dp))
                                            Text("添加 SnapPlus 磁贴",fontWeight=FontWeight.SemiBold)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Entry(Art.Pulse,"智能监听","添加独立的监听开关"){a.addTile(true)}
                                    }
                                    Panel(pad=16){
                                        LineTitle(Art.Photo,"自定义贴图")
                                        Text("在桌面或控制中心直接选照片、框选区域",Modifier.padding(vertical=8.dp),
                                            fontSize=13.sp,color=palette.onSurfaceVariant)
                                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                            FilledTonalButton({a.requestPinWidget()},Modifier.weight(1f).heightIn(min=48.dp),
                                                contentPadding=PaddingValues(horizontal=6.dp)){Text("添加桌面组件")}
                                            FilledTonalButton({a.addTile(false,true)},Modifier.weight(1f).heightIn(min=48.dp),
                                                contentPadding=PaddingValues(horizontal=6.dp)){Text("添加贴图磁贴")}
                                        }
                                    }
                                    Panel(pad=14){Entry(Art.Bolt,"运行与功耗",policy.mode.title+" · 查看今日统计"){powerPage=true}}
                                    Panel(pad=16) {
                                        Entry(Art.Photo,"截图小窗",if(allowed)"轻点或拖动固定，拉底条缩放，快速上划关闭" else "开启后可预览、贴图和分享",allowed && preview,::flipPreview)
                                        HorizontalDivider(Modifier.padding(vertical=5.dp),color=palette.surfaceVariant)
                                        ToolbarSettings()
                                        LatestPinSettings()
                                        Entry(Art.Crop,"截取区域贴图","返回上一屏，框选要贴到屏幕上的区域",click=::region)
                                        Entry(Art.Folder,"从相册贴图","也可在相册中分享给 SnapPlus"){pick()}
                                    }
                                    Panel {
                                        Entry(Art.Bubble,"悬浮球","轻点截图，拖动贴边，长按关闭",orb,::bubble)
                                        Spacer(Modifier.height(18.dp))
                                        Choice(listOf(Art.Bubble to "小",Art.Bubble to "标准",Art.Bubble to "大"),orbSize){
                                            orbSize=it;p.edit().putInt("size",listOf(44,52,62)[it]).apply();OrbService.update()
                                        }
                                        Spacer(Modifier.height(20.dp))
                                        Text("不透明度    ${(alpha*100).roundToInt()}%",fontWeight=FontWeight.Medium,fontSize=14.sp,color=palette.onSurface)
                                        Slider(alpha,{alpha=it;p.edit().putFloat("opacity",it).apply();OrbService.update()},valueRange=.35f..1f)
                                    }
                                    Panel(pad=16){
                                        Entry(Art.Magic,"灵动效果","监听时旋转花瓣，切换页面时轻弹",expressive){expressive=!expressive;p.edit().putBoolean("expressive",expressive).apply()}
                                        Entry(Art.Phone,"触感反馈","快捷截图成功时轻振",vibrate){vibrate=!vibrate;p.edit().putBoolean("vibrate",vibrate).apply()}
                                        Entry(Art.Shield,"授权与通知",if(ready)"$authority 已连接" else "点按连接 $authority",click=::permit)
                                    }
                                    Panel {
                                        LineTitle(Art.Video,"屏幕录制")
                                        Spacer(Modifier.height(10.dp))
                                        if(!ready)TextButton(onClick=::permit){Text("连接 $authority 后使用")}
                                        RecordingProfiles()
                                        RecordButton(ready)
                                    }
                                }
                                2 -> {
                                    Panel(pad=16){Entry(Art.Folder,"自定义贴图","从上一屏框选，或选择相册图片"){pinMenu=true}}
                                    if(galleryLive)Panel {RecentCaptures(shots,{viewer=it},{help=true},{a.tell(it)})}
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(100.dp).background(Brush.verticalGradient(listOf(Color.Transparent,palette.background.copy(alpha=.94f),palette.background))))
            Row(Modifier.align(Alignment.BottomCenter).padding(start=16.dp,end=16.dp,bottom=10.dp)
                .widthIn(max=450.dp).fillMaxWidth().shadow(12.dp,CircleShape,spotColor=Color(0x50463B50),ambientColor=Color(0x40463B50))
                .clip(CircleShape).background(palette.surface).padding(horizontal=6.dp,vertical=6.dp)){
                tabs.forEachIndexed { i,title ->
                    val pos=(1f-abs((page-i)+pager.currentPageOffsetFraction)).coerceIn(0f,1f)
                    val bump=remember { Animatable(0f) }
                    LaunchedEffect(pager.settledPage,animate){
                        if(animate && pager.settledPage==i){
                            bump.animateTo(1f,tween(115))
                            bump.animateTo(0f,spring(.55f,460f))
                        }
                    }
                    val ink=lerp(palette.onSurfaceVariant,palette.primary,pos)
                    Column(Modifier.weight(1f).semantics{selected=page==i}.press(title){go(i)}.heightIn(min=54.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        Box(Modifier.graphicsLayer{scaleX=.93f+.12f*pos+.09f*bump.value;scaleY=scaleX;translationY=-(pos*2.dp.toPx()+bump.value*2.dp.toPx());rotationZ=(if(i%2==0)1 else -1)*bump.value*7}){
                            Glyph(icons[i],23,ink)
                        }
                        Text(title,fontSize=11.sp,lineHeight=17.sp,color=ink,fontWeight=if(i==page)FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
    if(viewer!=null && galleryLive && shots.isNotEmpty())CaptureViewer(shots,viewer!!.coerceIn(0,shots.lastIndex),{viewer=null},{viewer=null;a.tell(it)})
    LaunchedEffect(shots.size){if(shots.isEmpty())viewer=null}
    AnimatedVisibility(powerPage,enter=slideInHorizontally{it/4}+fadeIn(),exit=slideOutHorizontally{it/4}+fadeOut()){
        EnergyPage(policy,flags,live,{policy=it;PowerPrefs.write(a,it)}){powerPage=false}
    }
}
