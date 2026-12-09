package org.duofold.live
import android.content.Context
import android.graphics.*
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.viewinterop.AndroidView

/** AGSL adaptation of chuspeeism/iphone-duo's screenColor: 25 weighted taps,
 * 72px progressive radius, projected UI rays and edge darkening. MIT notice bundled. */
internal object DuoGlassShader {
 val source="""
 uniform shader content;
 uniform shader mip1; uniform shader mip2; uniform shader mip3; uniform shader mip4; uniform shader mip5; uniform shader mip6; uniform shader mip7;
 uniform float lightBlur;
 uniform float aaStrength;
 half3 sampleLevel(float2 p,float lod){
  // A bounded trilinear prefilter reuses existing mip levels, including at zero blur.
  lod=max(lod,aaStrength);
  if(lod<1.0)return mix(content.eval(p).rgb,mip1.eval(p).rgb,half(lod));
  if(lod<2.0)return mix(mip1.eval(p).rgb,mip2.eval(p).rgb,half(lod-1.0));
  if(lod<3.0)return mix(mip2.eval(p).rgb,mip3.eval(p).rgb,half(lod-2.0));
  if(lod<4.0)return mix(mip3.eval(p).rgb,mip4.eval(p).rgb,half(lod-3.0));
  if(lod<5.0)return mix(mip4.eval(p).rgb,mip5.eval(p).rgb,half(lod-4.0));
  if(lod<6.0)return mix(mip5.eval(p).rgb,mip6.eval(p).rgb,half(lod-5.0));
  return mix(mip6.eval(p).rgb,mip7.eval(p).rgb,half(clamp(lod-6.0,0.0,1.0)));
 }
 uniform float2 texSize;
 uniform float2 origin;
 uniform float2 extent;
 uniform float2 sampleScale;
 uniform float2 sampleOffset;
 uniform float2 motionOffset;
 uniform float progress;
 uniform float opaqueContent;
 uniform float foldRadians;
 uniform float inner;
 uniform float fallback;
 uniform float horizontal;
 uniform float reverse;
 uniform float intensity;
 uniform float blurStrength;
 uniform float seamOffset;
 uniform float reflectedCover;
 uniform float fillCoverHinge;
 uniform float appPreview;
 uniform float windowReveal;
 uniform float earlyStretch;
 uniform float endStretch;
 uniform float startupEasing;
 uniform float verticalCompression;
 float coverAt(float x,float t){
  float a=3.141592654-t,c=cos(a),sn=sin(a);
  float hx=-0.23396,hz=-0.550084,px=hx-x*7.73936;
  float anchor=(c*hx+sn*hz)*(-39.75052)/(-sn*hx+c*hz+0.275454-40.0);
  float point=(c*px+sn*hz)*(-39.75052)/(-sn*px+c*hz+0.275454-40.0);
  return (point-anchor)/(7.73936*39.75052/39.174462);
 }
 float earlyCover(float x,float t,float original){
  float joinAngle=1.047197551;
  if(t>=joinAngle)return original;
  float end=coverAt(x,joinAngle),distance=max(0.0,x-end);
  float endSlope=-(coverAt(x,joinAngle+0.0001)-coverAt(x,joinAngle-0.0001))/0.0002*joinAngle;
  // Slider preserves the original 0–100% scale and extrapolates to 300%.
  float startSlope=max(0.0,3.0*distance-endSlope)*mix(0.05,0.9,clamp(earlyStretch,0.0,3.0));
  float u=clamp(t/joinAngle,0.0,1.0),u2=u*u,u3=u2*u;
  float stretch=(u3-2.0*u2+u)*startSlope+(-2.0*u3+3.0*u2)*distance+(u3-u2)*endSlope;
  return x-stretch;
 }

 float innerAt(float x,float t,float span){
  float c=cos(t),sn=sin(t),z=-0.025974;
  float anchor=sn*z*(-39.75052)/(c*z+0.275454-40.0);
  float px=-x*7.89935;
  float point=(c*px+sn*z)*(-39.75052)/(-sn*px+c*z+0.275454-40.0);
  return (anchor-point)/7.89935;
 }
 float earlyInner(float x,float t,float original,float span){
  float joinAngle=1.047197551;
  if(t>=joinAngle)return original;
  float end=innerAt(x,joinAngle,span),distance=max(0.0,x-end);
  float endSlope=-(innerAt(x,joinAngle+0.0001,span)-innerAt(x,joinAngle-0.0001,span))/0.0002*joinAngle;
  // Slider preserves the original 0–100% scale and extrapolates to 300%.
  float startSlope=max(0.0,3.0*distance-endSlope)*mix(0.05,0.9,clamp(earlyStretch,0.0,3.0));
  float u=clamp(t/joinAngle,0.0,1.0),u2=u*u,u3=u2*u;
  float stretch=(u3-2.0*u2+u)*startSlope+(-2.0*u3+3.0*u2)*distance+(u3-u2)*endSlope;
  return x-stretch;
 }

 // Shade in physical panel coordinates, independently of the stretched texture.
 float windowShadeEdge(float axis,float isInner,float isFallback){
  return clamp(isInner>0.5 ? (isFallback>0.5 ? 1.0-axis : 1.0-2.0*axis) : axis,0.0,1.0);
 }
 float windowShadeAmount(float motion,float edge,float strength){
  return min(1.0,2.0*motion*pow(clamp((edge-0.2)/0.8,0.0,1.0),1.35)*strength);
 }
 // Missing projected samples beyond the incoming cover's hinge can expose the
 // same native app underneath. Feather the boundary over the sampling footprint.
 float coverBackdropWeight(float coordinate,float footprint,float support){
  return (1.0-clamp(support,0.0,1.0))*(1.0-smoothstep(-footprint,0.0,coordinate));
 }
 ${MotionGlassShader.source}
 half4 main(float2 p) {
  float2 uv=(p-origin)/extent;
  if(any(lessThan(uv,float2(0))) || any(greaterThan(uv,float2(1)))) return half4(0);
  uv=motionWarp(uv);
  float axis=mix(uv.x,uv.y,horizontal);
  axis=mix(axis,1.0-axis,reverse);
  // Project the folded physical panel through the reference's fixed eye at z=40.
  // Work in canonical hinge coordinates, then map back to screenshot orientation.
  if(inner>0.5 && fallback<0.5 && axis>=0.5+seamOffset) return half4(0);
  float across=mix(uv.y,uv.x,horizontal);
  float a=foldRadians;
  float c=cos(a), sn=sin(a);
  float width=inner>0.5 ? 15.7987 : 7.73936;
  float px=inner>0.5 ? (-7.89935+axis*width) : (-0.23396-axis*width);
  if(inner>0.5 && fallback>0.5) px=(axis-1.0)*7.89935;
  float py=(1.0-across)*11.1035+0.34562-5.8974;
  float pz=inner>0.5 ? 0.24948 : -0.27463;
  if(inner<0.5 || px<0.0){float z=pz-0.275454;float oldX=px;px=c*oldX+sn*z;pz=-sn*oldX+c*z+0.275454;}
  float depth=(0.24948-40.0)/(pz-40.0);
  float projectedX=px*depth;
  float projectedY=py*depth;
  float mapped=(projectedX+7.89935)/15.7987;
  float edge=(mapped-0.5)/(-0.5);
  if(inner>0.5 && fallback>0.5){mapped=1.0+projectedX/7.89935;edge=1.0-mapped;}
  if(inner<0.5){
   float hx=-0.23396, hz=-0.27463-0.275454;
   float foldedX=c*hx+sn*hz;
   float foldedZ=-sn*hx+c*hz+0.275454;
   float anchorDepth=(0.24948-40.0)/(foldedZ-40.0);
   float anchor=foldedX*anchorDepth;
   // Keep the cover's fixed edge flush at both corners. Perspective is relative
   // to that edge, not to the reference model's offset screen plane.
   projectedY/=anchorDepth;
   float frameWidth=7.73936*(40.0-0.24948)/(40.0-0.825538);
   mapped=(projectedX-anchor)/frameWidth;
   edge=mapped;
  }
  float corrected=mix(mapped,1.0-mapped,reverse);
  float projectedAcross=1.0-(projectedY-(0.34562-5.8974))/11.1035;
  float2 sourceUV=horizontal>0.5 ? float2(projectedAcross,corrected) : float2(corrected,projectedAcross);
  // V2 smoothly advances cover stretch. Keep original projectedAcross,
  // edge shading and perspective. Beyond the early-curve join, the original
  // horizontal mapping passes through exactly.
  if(windowReveal>0.5){
   float limited=inner>0.5 ? max(mapped,axis) : earlyCover(axis,3.141592654-a,mapped);
   if(inner<0.5)limited/=mix(1.0,clamp(endStretch,0.8,1.5)/0.8,smoothstep(0.523598776,1.047197551,3.141592654-a));
   if(inner>0.5){
    float innerHinge=fallback>0.5 ? 1.0 : 0.5;
    if(axis<innerHinge){
     float x=(innerHinge-axis)/innerHinge;
     float distance=earlyInner(x,a,innerAt(x,a,innerHinge),innerHinge);
     // Low settings reduce the displacement from flat; they must never
     // divide the source distance by <1 and introduce inward compression.
     if(endStretch<0.8)distance=mix(x,clamp(distance,0.0,x),clamp(endStretch/0.8,0.0,1.0));
     else distance/=mix(1.0,clamp(endStretch,0.8,1.5)/0.8,smoothstep(0.523598776,1.047197551,a));
     limited=innerHinge-innerHinge*distance;
    }else limited=axis;
   }
   float correctedV2=mix(limited,1.0-limited,reverse);
   if(horizontal>0.5)sourceUV.y=correctedV2;else sourceUV.x=correctedV2;
  }
  float seamMask=0.0;
  if(inner>0.5 && fallback<0.5 && seamOffset>0.0){
   seamMask=1.0-smoothstep(max(0.5,0.5+seamOffset-0.05),0.5+seamOffset,axis);
   if(axis>=0.5)sourceUV=uv;
  }
  // Cover startup: reach opacity before separating the captured image from
  // the live image below it. Smooth geometry only within the first few degrees.
  if(windowReveal>0.5 && startupEasing>0.5)sourceUV=mix(uv,sourceUV,smoothstep(0.015,0.05,progress));
  // Preserve the exact original projection at the default, including rotation.
  if(verticalCompression!=1.0){
   float amount=clamp(verticalCompression,0.0,2.0);
   if(horizontal>0.5)sourceUV.x=uv.x+(sourceUV.x-uv.x)*amount;
   else sourceUV.y=uv.y+(sourceUV.y-uv.y)*amount;
  }
  sourceUV=sourceUV*sampleScale+sampleOffset;
  float shaderProgress=inner>0.5 ? clamp(a/1.570796327,0.0,1.0) : clamp((3.141592654-a)/1.570796327,0.0,1.0);
  float motion=smoothstep(0.0,1.0,shaderProgress);
  // Keep the 72 source-pixel reference radius, including the image's black margins.
  float shadeEdge=windowReveal>0.5 ? windowShadeEdge(axis,inner,fallback) : edge;
  float blurEdge=shadeEdge;
  if(inner>0.5 && fallback<0.5)blurEdge=(shadeEdge+2.0*seamOffset)/(1.0+2.0*seamOffset);
  if(reflectedCover>0.5)blurEdge=max(blurEdge,(2.0*seamOffset-axis)/(1.0+2.0*seamOffset));
  float radius=72.0*motion*pow(clamp(blurEdge,0.0,1.0),1.35);
  radius*=blurStrength*(inner>0.5?1.25:1.0);
  float2 footprint=max((0.5+aaStrength)/texSize,float2(radius)*0.75/texSize);
  half3 color=half3(0);
  float support=0.0;
  if(radius<0.01){
   float2 coverage=smoothstep(-footprint,footprint,sourceUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sourceUV));
   support=coverage.x*coverage.y;
   color=sampleLevel(clamp(sourceUV,float2(0),float2(1))*texSize,0.0)*half(support);
  }else if(lightBlur>0.5){
   float2 coverage=smoothstep(-footprint,footprint,sourceUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sourceUV));
   support=coverage.x*coverage.y;
   color=sampleLevel(clamp(sourceUV,float2(0),float2(1))*texSize,log2(max(1.0,radius)))*half(support);
  }else{
  for(int y=-2;y<=2;y++) {
   for(int x=-2;x<=2;x++) {
    float wx=x==0?6.0:(abs(float(x))==1.0?4.0:1.0);
    float wy=y==0?6.0:(abs(float(y))==1.0?4.0:1.0);
    float2 sampleUV=sourceUV+float2(float(x),float(y))*radius/texSize;
    float2 coverage=smoothstep(-footprint,footprint,sampleUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sampleUV));
    float weight=coverage.x*coverage.y*wx*wy/256.0;
    support+=weight;
    color+=sampleLevel(clamp(sampleUV,float2(0),float2(1))*texSize,log2(max(1.0,radius)))*half(weight);
   }
  }
  }
  if(appPreview>0.5 && support<1.0){
   // All projected app samples use the same filtered texture as Home. Fill
   // any uncovered footprint from that frost so a passing hinge stays opaque.
   float2 backdropUV=(p-origin)/extent*sampleScale+sampleOffset;
   color+=sampleLevel(clamp(backdropUV,float2(0),float2(1))*texSize,log2(max(1.0,radius)))*half(1.0-support);
  }else if(fillCoverHinge>0.5){
   float coordinate=mix(sourceUV.x,sourceUV.y,horizontal);
   coordinate=mix(coordinate,1.0-coordinate,reverse);
   float weight=coverBackdropWeight(coordinate,mix(footprint.x,footprint.y,horizontal),support);
   if(weight>0.0)color+=content.eval(clamp((p-origin)/extent,float2(0),float2(1))*texSize).rgb*half(weight);
  }
  float darkening=windowShadeAmount(motion,shadeEdge,intensity);
  color*=half(1.0-darkening);
  float alpha=opaqueContent>0.5?1.0:smoothstep(0.0,(windowReveal>0.5 && startupEasing>0.5)?0.015:0.035,progress);
  if(inner>0.5 && fallback<0.5 && axis>=0.5)alpha*=seamMask;
  return half4(color*half(alpha),half(alpha));
 }
 """.trimIndent()
}
@Composable internal fun DuoGlassSurface(angle:Float,amount:Float,intensity:Float,inner:Boolean,rotation:Int,frozenFrame:GlassFrame?=null,reflectedCover:Boolean=false,opaqueContent:Boolean=false,liveFrame:GlassFrame?=null){
 // Incoming screenshot-mode content uses the same live SurfaceView as normal mode.
 // Outgoing content and the bounded incoming remap hold use a window-buffer composite.
 val context=androidx.compose.ui.platform.LocalContext.current
 val nativeTest=context.getSharedPreferences("standalone",0).let{it.getBoolean("dual",false)&&it.getBoolean("screenshot_native_test",false)}
 // Incoming app renders itself. Only the outgoing snapshot needs this shader.
 if(nativeTest&&frozenFrame==null)return
 val frame=frozenFrame ?: liveFrame ?: GlassFrames.frame
 val coordinatedSnapshot=FoldingModeSettings.coordinatedSnapshots(RuntimeSettings.get(context))
 val running=!coordinatedSnapshot && frozenFrame==null && amount>.003f && LiveAngles.poseAvailable()
 DisposableEffect(running){GlassFrames.configure(context);if(running)GlassFrames.acquire();onDispose{if(running)GlassFrames.release()}}
 // Keep a valid exclusion handle for the initial exact-app capture, without
 // attaching the legacy full-screen renderer or its angle/vsync listeners.
 if(coordinatedSnapshot && frozenFrame==null && liveFrame==null && !reflectedCover){
  AndroidView(factory={CaptureExclusionSurface(it)},modifier=Modifier.fillMaxSize())
  return
 }
 if(opaqueContent && frozenFrame!=null){
  AndroidView(factory={ScreenshotGlassView(it)},modifier=Modifier.fillMaxSize(),update={it.configure(frozenFrame,amount,intensity,inner,rotation,angle)})
  return
 }
 if(!reflectedCover && frozenFrame==null && liveFrame==null && !context.getSharedPreferences("standalone",0).getBoolean("dual",false)){
  AndroidView(factory={PreparedGlassHost(it)},modifier=Modifier.fillMaxSize(),update={it.configure(frame,amount,intensity,inner,rotation,angle)})
  return
 }
 AndroidView(factory={FrostSurface(it,reflectedCover=reflectedCover)},modifier=Modifier.fillMaxSize(),update={it.configure(frame,amount,intensity,inner,rotation,frozenFrame!=null,angle,opaqueContent,if(liveFrame!=null)IncomingGhostDiagnostic.mode else 0)})
}
internal class FrostSurface(context:Context,private val preview:Boolean=false,private val reflectedCover:Boolean=false,private val standardAnimation:Boolean=false,private val homeScene:Boolean=false,private val workspaceScene:Boolean=false,preparedProgram:RuntimeShader?=null,private val preparedPrimary:Boolean=false):SurfaceView(context),SurfaceHolder.Callback {
 private val preferences=context.getSharedPreferences("standalone",0)
 private val runtimeSettings=RuntimeSettings.get(context)
 private var projectedBlur:ProjectedSystemGlassBlur?=null
 private var peerMode=FoldingModeSettings.selectedLiveV3(runtimeSettings)
 private var projectedDraw=false
 private var systemDraw=false
 // Use the ordinary buffer-post path for prepared primary glass. Every draw
 // clears and validates its source; no separate transparent-buffer round trip.
 private fun preparedLive()=preparedPrimary && FoldingModeSettings.standaloneLiveV2(runtimeSettings)
 private var alignPreparedAngle=false
 private var revealPreparedDraw=false
 var preparedStandby=false
  set(value){
   if(field==value)return
   field=value
   if(value)projectedBlur?.clear()
   hidePreparedGlass()
   alignPreparedAngle=!value
   readinessGeneration++
   readinessPending=false
   lastReadyCapture=-1
   lastReadyEndpoint=-1
  }
 private var hingeAngle=Float.NaN
 private var targetAngle=Float.NaN
 private var renderedAngle=Float.NaN
 private var lastFrameNanos=0L
 private var angleListening=false
 private var paintedEffect=false
 private var postedStartupShade=false
 private var fallbackReason=""
 private fun fallback(reason:String){if(reason!=fallbackReason){if(!inner)CoverStartupTrace.event("FALLBACK ${reason.ifEmpty{"cleared"}}; angle=$targetAngle; amount=$amount");if(reason.isNotEmpty() || fallbackReason.isNotEmpty())RecoveryLog.add("Glass fallback ${if(inner) "inner" else "cover"}: ${reason.ifEmpty{"cleared"}}; angle=$targetAngle; amount=$amount");fallbackReason=reason}}
 private val clearGuard=object:Runnable{override fun run(){
  if(!holder.surface.isValid)return
  if(preparedLive()){
   if(fastRateWanted==true && (preparedStandby || LiveAngles.liveV2RenderSession()==0L))preferFastRefresh()
  }
  if(paintedEffect && (!LiveAngles.poseAvailable() || !LiveAngles.effectAllowed || (!inner && targetAngle<=0f))){
   amount=0f;renderedAngle=Float.NaN;requestDraw()
  }else if(postedStartupShade)requestDraw() // Recheck expiry even if input or capture delivery stops.
  postDelayed(this,if(preparedLive() && !LiveAngles.liveV2InProgress() && fastRateWanted!=true && !paintedEffect)500 else 100)
 }}
 private var openThreshold=172f
 private var liveV2=false
 private var smoothingMs=FrameSmoothing.DEFAULT_MS
 private var bufferWidth=0;private var bufferHeight=0
 private var motionResolution=RenderQuality.DEFAULT_RESOLUTION
 private var resolutionPinned=false
 private fun selectMotionResolution(angle:Float){
  if(standardAnimation || preview)return // Coordinated renderers pin both panels at session start.
  if(!angle.isFinite())return
  val moving=angle>2f && angle<openThreshold
  if(moving && !resolutionPinned){motionResolution=AdaptiveResolution.beginAnimation(preferences);resolutionPinned=true;updateBufferSize()}
  if(!moving)resolutionPinned=false
 }
 private var outputWidth=0;private var outputHeight=0;private var outputFormat=0
 private fun updateBufferSize(){
  if(preview || width<=0 || height<=0)return
  val prefs=preferences
  val w=GlassEffectSettings.bufferDimension(prefs,width,motionResolution);val h=GlassEffectSettings.bufferDimension(prefs,height,motionResolution)
  if(w!=bufferWidth || h!=bufferHeight){bufferWidth=w;bufferHeight=h;holder.setFixedSize(w,h)}
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);updateBufferSize()}
 private val angleListener=LiveAngles.Listener { value,_ ->
  selectMotionResolution(value)
  if(!preparedStandby && value.isFinite() && (value!=targetAngle||LiveAngles.hingePauseAt>0)){targetAngle=value;requestDraw()}
 }
 private var diagnosticMode=0
 private var opaqueContent=false
 private var frozen=false;private var frame:GlassFrame?=null;private var amount=0f;private var intensity=RenderQuality.DEFAULT_GLASS;private var inner=false;private var rotation=0
 private val basePaint=Paint(Paint.FILTER_BITMAP_FLAG)
 private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
 private val motionOffset=FloatArray(2)
 private val mipMatrix=Matrix()
 private val captureSize=Point()
 private val motionListener:()->Unit={if(!preparedStandby && !preview && !frozen)requestDraw()}
 private var program:RuntimeShader?=null
 private var aaNode:RenderNode?=null
 private var edgeShader:RuntimeShader?=null
 private var edgeEffectKey=""
 // The shader belongs to this painter. Its appearance uniforms change only on
 // a settings revision or a panel-role change, independently of texture/pose.
 private var profileRevision = -1L
 private var profileInner = false
 // Each painter owns one RuntimeShader for its whole lifetime. New captures of the same
 // size rebind the texture children without rebuilding the unchanged layout and appearance.
 private class GlassUniform(private val name:String) {
  private var x=Float.NaN
  private var y=Float.NaN
  fun set(shader:RuntimeShader,value:Float) {
   if(value==x)return
   shader.setFloatUniform(name,value)
   x=value
  }
  fun set(shader:RuntimeShader,first:Float,second:Float) {
   if(first==x && second==y)return
   shader.setFloatUniform(name,first,second)
   x=first;y=second
  }
 }
 private val blurStrengthUniform=GlassUniform("blurStrength")
 private val fillCoverHingeUniform=GlassUniform("fillCoverHinge")
 private val appPreviewUniform=GlassUniform("appPreview")
 private val opaqueContentUniform=GlassUniform("opaqueContent")
 private val texSizeUniform=GlassUniform("texSize")
 private val originUniform=GlassUniform("origin")
 private val sampleScaleUniform=GlassUniform("sampleScale")
 private val motionOffsetUniform=GlassUniform("motionOffset")
 private val sampleOffsetUniform=GlassUniform("sampleOffset")
 private val extentUniform=GlassUniform("extent")
 private val progressUniform=GlassUniform("progress")
 private val intensityUniform=GlassUniform("intensity")
 private val foldRadiansUniform=GlassUniform("foldRadians")
 private val fallbackUniform=GlassUniform("fallback")
 private var shaderRotation = -1
 private var profileMode = "light"
 private var profileBlur = 0f
 private var profileAaMode = 0
 private var profileAaStrength = 0f
 private var profileSeam = .07f

 private fun updateEffectSettings() {
  val revision = runtimeSettings.revision()
  if (revision == profileRevision && inner == profileInner) return
  profileMode = GlassRenderOptions.mode(context)
  profileBlur = if (profileMode == "light" || profileMode == "normal")
   RenderQuality.blur(preferences.getFloat("blur_strength", RenderQuality.DEFAULT_BLUR)) else 0f
  val aa = preferences.getBoolean("antialias_enabled", true)
  profileAaMode = if (aa) RenderQuality.aaMode(preferences.getInt("antialias_method_v2", 0)) else 0
  profileAaStrength = if (aa) RenderQuality.antialias(preferences.getFloat("antialias_strength", .35f)) else 0f
  val shader = program ?: return
  val early = if (inner) .9f else 2.7f
  val end = if (inner) .6f else 1.25f
  val compression = if (inner) .4f else .9f
  fun tuned(key: String, default: Float, min: Float, max: Float): Float {
   val value = preferences.getFloat(key, default)
   return if (value.isFinite()) value.coerceIn(min, max) else default
  }
  shader.setFloatUniform("inner", if (inner) 1f else 0f)
  shader.setFloatUniform("reflectedCover", if (reflectedCover) 1f else 0f)
  shader.setFloatUniform("lightBlur", if (profileMode == "light") 1f else 0f)
  shader.setFloatUniform("aaStrength", profileAaStrength)
  shader.setFloatUniform("earlyStretch", tuned(if (inner) "inner_early_stretch" else "early_stretch", early, 0f, 3f))
  val enhanced = preferences.getBoolean(if (inner) "inner_enhanced_end_stretch" else "enhanced_end_stretch", true)
  shader.setFloatUniform("endStretch", if (enhanced) tuned(if (inner) "inner_end_stretch" else "end_stretch", end, if (inner) 0f else .8f, 1.5f) else .8f)
  shader.setFloatUniform("verticalCompression", tuned(if (inner) "inner_vertical_compression" else "cover_vertical_compression", compression, 0f, 2f))
  shader.setFloatUniform("startupEasing", if (preferences.getBoolean(if (inner) "inner_startup_easing" else "startup_easing", true)) 1f else 0f)
  shader.setFloatUniform("windowReveal", if (preferences.getBoolean("window_reveal_v2", true)) 1f else 0f)
  profileSeam = RenderQuality.seam(preferences.getFloat("seam_offset", .07f))
  shader.setFloatUniform("seamOffset", profileSeam)
  profileInner = inner
  profileRevision = revision
 }
 // The standard incoming inner shader is identically transparent past the physical seam.
 // Below the black threshold the existing fade also hides everything inside the hinge.
 // Retain two *output* pixels around both boundaries for fractional scaling and antialiasing.
 private fun drawVisibleInnerGlass(canvas:Canvas) {
  val horizontalAxis = rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180
  val span = (if(horizontalAxis) width else height).toFloat()
  val rasterSpan = if(horizontalAxis) canvas.width else canvas.height
  val margin = 2f * span / maxOf(1, rasterSpan)
  val start = if(InnerPanelFade.visibility(hingeAngle) == 0f) maxOf(0f, span * .5f - margin) else 0f
  val end = minOf(span, span * (.5f + profileSeam) + margin)
  val reverse = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_180
  val low = if(reverse) span - end else start
  val high = if(reverse) span - start else end
  if(horizontalAxis) canvas.drawRect(low, 0f, high, height.toFloat(), paint)
  else canvas.drawRect(0f, low, width.toFloat(), high, paint)
 }
 private fun drawGlass(canvas:Canvas,mode:Int,strength:Float){
  if(mode!=1){canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint);return}
  try{
   val node=aaNode ?: RenderNode("Duo edge AA layer").also{aaNode=it}
   val filter=edgeShader ?: RuntimeShader(AntiAliasShader.source).also{edgeShader=it}
   val px=width.toFloat()/canvas.width;val py=height.toFloat()/canvas.height
   val key="$px:$py:$strength"
   if(key!=edgeEffectKey){filter.setFloatUniform("aaStrength",strength);filter.setFloatUniform("aaPixelSize",px,py);node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(filter,"rendered"));edgeEffectKey=key}
   node.setPosition(0,0,width,height)
   val recorded=node.beginRecording(width,height)
   try{recorded.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)}finally{node.endRecording()}
   canvas.drawRenderNode(node)
  }catch(e:Exception){RecoveryLog.add("Edge AA fallback to lightweight: ${e.javaClass.simpleName}: ${e.message}");canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)}
 }
 private var bitmap:Bitmap?=null
 private var readinessGeneration=0
 private var readinessPending=false
 private var lastReadyCapture=-1L
 private var lastReadyEndpoint=-1L
 /** Tie readiness to this SurfaceView's next buffer, not its parent UI draw. */
 private fun trackReadyFrame(rendered:GlassFrame?,endpoint:Boolean){
  if(preparedStandby || preview || frozen || readinessPending)return
  if(!inner){
   if((!CoverStartupTrace.needsCommit() && !PreviewTransition.needsCoverCommit()) || reflectedCover || display?.displayId!=0 || rendered==null || rendered.stamp==lastReadyCapture || rendered.physicalId!=CoverBridge.identity(display) || rendered.width!=width || rendered.height!=height)return
   val gen=readinessGeneration;val episode=CoverStartupTrace.episode
   val note="capture=${rendered.stamp}; size=${rendered.width}x${rendered.height}; view=${width}x${height}; angle=$targetAngle; visual=$renderedAngle; amount=$amount; smoothing=$smoothingMs"
   readinessPending=true
   try{SurfaceControl.Transaction().use { transaction ->
    transaction.addTransactionCommittedListener(context.mainExecutor){
     if(gen==readinessGeneration && holder.surface.isValid && rendered.physicalId==CoverBridge.identity(display)){readinessPending=false;lastReadyCapture=rendered.stamp;CoverStartupTrace.commit(episode,note);PreviewTransition.coverFrameCommitted(rendered)}
    }
    applyTransactionToFrame(transaction)
   }}catch(e:Exception){readinessPending=false;CoverStartupTrace.event("COMMIT unavailable: ${e.javaClass.simpleName}")}
   return
  }
  val now=SystemClock.elapsedRealtime()
  if(endpoint){if(now-lastReadyEndpoint<50)return}
  else if(rendered==null || rendered.stamp==lastReadyCapture)return
  val gen=readinessGeneration
  readinessPending=true
  try{
   SurfaceControl.Transaction().use { transaction ->
    transaction.addTransactionCommittedListener(context.mainExecutor){
     if(gen==readinessGeneration && holder.surface.isValid){
      readinessPending=false
      if(endpoint)lastReadyEndpoint=SystemClock.elapsedRealtime() else lastReadyCapture=rendered!!.stamp
      HandoffFadeFrames.committed(true,rendered?.stamp ?: -1,endpoint)
      if(endpoint)PreviewTransition.innerEndpointCommitted() else if(rendered!=null)PreviewTransition.innerFrameSubmitted(rendered)
     }
    }
    applyTransactionToFrame(transaction)
   }
  }catch(e:Exception){readinessPending=false;RecoveryLog.add("Glass frame readiness unavailable: ${e.javaClass.simpleName}")}
 }
 private var bridgeDiagnosticEpisode=0
 private var diagnosticEpisode=0
 fun hidePreparedGlass(){
  postedStartupShade=false
  alpha=0f
  revealPreparedDraw=!preparedStandby
 }
 private fun drawStartupShade(canvas:Canvas):Boolean{
  if(amount<=.003f || !hingeAngle.isFinite() || !LiveAngles.fresh() || !LiveAngles.effectAllowed ||
      !LiveV2PrimaryReveal.rasterFits(canvas.width,canvas.height,bufferWidth,bufferHeight) ||
      outputWidth!=bufferWidth || outputHeight!=bufferHeight ||
      !LiveV2Outgoing.startupShadeAllowed(display,inner,width,height,rotation) ||
      StandaloneService.instance?.acceptsLiveV2Capture(LiveV2Outgoing.session)!=true)return false
  val progress=if(inner)amount else hingeAngle/90f
  return drawFoldShade(canvas,paint,width,height,inner,rotation,progress,intensity)
 }
 private fun validatePreparedFrame(rendered:GlassFrame?,endpoint:Boolean,canvas:Canvas):Boolean{
  if(!preparedPrimary || !liveV2 || preparedStandby)return true
  val session=LiveAngles.liveV2RenderSession()
  val role=PanelIdentity.nativeSlot(rendered?.physicalId)
  val eligible=rendered!=null && !endpoint && paintedEffect &&
      session>0 && (role<0 || (role==1)==inner) &&
      LiveV2Outgoing.primaryAllowed(display,width,height) &&
      rendered.matchesLivePrimary(display,session) && LiveAngles.poseAvailable() && LiveAngles.effectAllowed &&
      LiveV2PrimaryReveal.fits(rendered.width,rendered.height,width,height,canvas.width,canvas.height,bufferWidth,bufferHeight) &&
      LiveV2PrimaryReveal.fits(rendered.width,rendered.height,width,height,outputWidth,outputHeight,bufferWidth,bufferHeight) &&
      context.getSystemService(android.os.PowerManager::class.java).isInteractive &&
      !context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
  if(!eligible){
   canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
   projectedBlur?.clear()
   paintedEffect=false
  }
  // Existing startupFrame() records this buffer's commit. It does not gate drawing
  // or trigger another visibility update. Rejected pixels are cleared here.
  return eligible || endpoint
 }
 private var waitingForHandoffCommit=0L
 private var handoffCommitGeneration=-1
 private fun trackHandoffCommit(frame:GlassFrame?){
  val leg=LiveV2Outgoing.legStart
  val generation=readinessGeneration
  if(frame==null||leg<=0||!preparedPrimary||!liveV2||!paintedEffect||!LiveV2Outgoing.earlyHandoff||
      !LiveV2Outgoing.moving||(waitingForHandoffCommit==leg&&handoffCommitGeneration==generation))return
  val origin=LiveV2Outgoing.originSlot==(if(inner)1 else 0)
  if(origin){
   if(!LiveV2Outgoing.needsSourceCommit(leg,frame,display,inner))return
  }else if(LiveV2Outgoing.exchangeAt<=0||frame.stamp<LiveV2Outgoing.exchangeAt||
      LiveV2Outgoing.committedLeg==leg||!frame.matchesLivePrimary(display,leg))return
  waitingForHandoffCommit=leg
  handoffCommitGeneration=generation
  try{SurfaceControl.Transaction().use{t->
   t.addTransactionCommittedListener(context.mainExecutor){
    if(waitingForHandoffCommit==leg&&handoffCommitGeneration==generation)waitingForHandoffCommit=0
    if(generation==readinessGeneration&&holder.surface.isValid){
     if(origin)LiveV2Outgoing.sourceCommitted(leg,frame,display,inner)
     else LiveV2Outgoing.destinationCommit(leg,frame,display,inner)
    }
   }
   applyTransactionToFrame(t)
  }}catch(e:Exception){waitingForHandoffCommit=0}
 }
 private fun startupFrame(rendered:GlassFrame?,endpoint:Boolean,id:Int){
  if(preparedStandby || preview || frozen || reflectedCover || display?.displayId!=0)return
  if(!endpoint)trackHandoffCommit(rendered)
  if(rendered!=null && !HandoffStartupTrace.matches(id,rendered)){HandoffStartupTrace.event("OUTGOING_DRAW","physical=${rendered.physicalId}; not destination readiness",id=id);return}
  HandoffStartupTrace.event(if(rendered!=null)(if(projectedDraw)"SYSTEM_PROJECTED_DRAW" else if(systemDraw)"SYSTEM_BLUR_DRAW" else "GLASS_DRAW") else if(endpoint)"ENDPOINT_CLEAR" else if(paintedEffect)"FALLBACK_DRAW" else "CLEAR_DRAW",
   "rendering=${GlassRenderOptions.mode(context)}; rendererInner=$inner; view=${width}x${height}; amount=$amount; intensity=$intensity; angle=$targetAngle; visual=$renderedAngle; alpha=$alpha; shown=$isShown; reason=$fallbackReason",id=id)
  if(rendered==null || diagnosticEpisode==id || id==0 || !HandoffStartupTrace.matches(id,rendered))return
  diagnosticEpisode=id
  val generation=readinessGeneration
  val wasSystem=systemDraw
  val wasProjected=projectedDraw
  val frameNote="capture=${rendered.stamp}; physical=${rendered.physicalId}; rendererInner=$inner; view=${width}x${height}; amount=$amount; callback time, not photons"
  try{SurfaceControl.Transaction().use { t ->
   t.addTransactionCommittedListener(context.mainExecutor){
    val valid=generation==readinessGeneration && holder.surface.isValid && HandoffStartupTrace.matches(id,rendered)
    if(!valid && diagnosticEpisode==id)diagnosticEpisode=0
    HandoffStartupTrace.event(if(valid)(if(wasProjected)"SYSTEM_PROJECTED_COMMIT" else if(wasSystem)"SYSTEM_BLUR_COMMIT" else "GLASS_COMMIT") else "GLASS_COMMIT_INVALIDATED",
     frameNote,id=id)
   }
   applyTransactionToFrame(t)
  }}catch(e:Exception){diagnosticEpisode=0;HandoffStartupTrace.event("DIAGNOSTIC_COMMIT_ERROR",e.javaClass.simpleName,id=id)}
 }
 private var frameQueued=false
 private var dirty=true
 private var appliedRate=0f
 private val choreographer=Choreographer.getInstance()
 private val vsync=Choreographer.FrameCallback { now ->
  frameQueued=false
  if(holder.surface.isValid && dirty){
   dirty=false
   if(!preparedStandby && !preview && targetAngle.isFinite() && LiveAngles.fresh()){
    val dt=if(lastFrameNanos==0L)8.33f else (now-lastFrameNanos)/1_000_000f
    renderedAngle=FrameSmoothing.start(renderedAngle,targetAngle,inner,preferences.getBoolean("window_reveal_v2",true),preferences.getBoolean("startup_easing",true))
    renderedAngle=if(liveV2)FrameSmoothing.liveStep(renderedAngle,targetAngle,dt,smoothingMs) else FrameSmoothing.step(renderedAngle,targetAngle,dt,smoothingMs)
    val unwind=LiveAngles.pauseFraction()
    hingeAngle=HingePausePolicy.pose(renderedAngle,inner,openThreshold,unwind)
    val normal=DuoShadeCurve.progress(hingeAngle,inner,openThreshold)
    amount=if(unwind==0f&&inner && !frozen && !reflectedCover)MotionGlass.innerAmount(normal,targetAngle>=FoldThreshold.sanitize(openThreshold),record=true)
      else DuoShadeCurve.presentationProgress(hingeAngle,targetAngle,inner,openThreshold)
   }
   lastFrameNanos=now
   drawFrame()
   if(!preparedStandby && !preview && LiveAngles.fresh() && targetAngle.isFinite() && (kotlin.math.abs(renderedAngle-targetAngle)>=.01f || inner && MotionGlass.returning() || LiveAngles.hingePauseAt>0&&LiveAngles.pauseFraction()<1f))requestDraw()
  }
 }
 private fun requestDraw(){dirty=true;if(!frameQueued && holder.surface.isValid){frameQueued=true;choreographer.postFrameCallback(vsync)}}
 private var fastRateWanted:Boolean?=null
 private fun preferFastRefresh(refreshModes:Boolean=false){
  if(!holder.surface.isValid)return
  val fast=!preparedLive() || (!preparedStandby && LiveAngles.liveV2RenderSession()!=0L)
  if(!refreshModes && fastRateWanted==fast)return
  val d=display
  val rate=if(!fast)0f else if(d==null)60f else {
   val mode=d.mode
   d.supportedModes.filter{it.physicalWidth==mode.physicalWidth && it.physicalHeight==mode.physicalHeight}
    .maxOfOrNull{it.refreshRate}?.coerceAtMost(120f) ?: 60f
  }
  runCatching{
   if(rate!=appliedRate)holder.surface.setFrameRate(rate,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
   appliedRate=rate;fastRateWanted=fast
  }
 }
 init{setZOrderOnTop(true);holder.setFormat(PixelFormat.TRANSLUCENT);holder.addCallback(this);importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  try{program=preparedProgram?:RuntimeShader(DuoGlassShader.source)}catch(e:Exception){RecoveryLog.add("Glass shader compilation failed: ${e.message}")}
 }
 fun configure(next:GlassFrame?,amount:Float,intensity:Float,inner:Boolean,rotation:Int,frozen:Boolean=false,angle:Float=Float.NaN,opaqueContent:Boolean=false,diagnosticMode:Int=0){if(this.inner!=inner){
   readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1
   bitmap=null
  }
  if(angle.isFinite() && (preparedStandby || revealPreparedDraw))targetAngle=angle
  peerMode=FoldingModeSettings.selectedLiveV3(runtimeSettings)
  val useLiveV2=!standardAnimation && !preview && !frozen && FoldingModeSettings.standaloneLiveV2(runtimeSettings)
  if(preparedPrimary && liveV2!=useLiveV2){
   alpha=0f;revealPreparedDraw=!preparedStandby
  }
  liveV2=useLiveV2
  smoothingMs=FrameSmoothing.sanitize(preferences.getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS))
  if(alignPreparedAngle && liveV2 && angle.isFinite()){
   renderedAngle=if(LiveV2Outgoing.earlyHandoff)LiveV2Outgoing.continuePrimaryAngle(angle,SystemClock.elapsedRealtimeNanos(),smoothingMs) else angle
   lastFrameNanos=0L;alignPreparedAngle=false
  }
  this.diagnosticMode=diagnosticMode;this.opaqueContent=ScreenshotRenderPolicy.opaqueEffect(standardAnimation,opaqueContent);this.hingeAngle=angle;this.frozen=frozen;frame=next;this.amount=amount;this.intensity=intensity;this.inner=inner;this.rotation=rotation
  openThreshold=preferences.getFloat("open_threshold",172f)
  selectMotionResolution(angle)
  // Embedded panels already have their own vsync scheduler and no attached SurfaceView.
  if(!standardAnimation)requestDraw()}
 // Same shader/uniform/settings code as normal Windowed Glass. Only its texture is retained.
 @JvmOverloads fun configureStandardSnapshot(next:GlassFrame,raw:Float,visual:Float,inner:Boolean,rotation:Int,earlyClosingSource:Boolean=false,restAngle:Float=180f){
  check(standardAnimation)
  val prefs=preferences
  val open=prefs.getFloat("open_threshold",172f)
  val amount=if(inner&&earlyClosingSource)DuoShadeCurve.closingSourceProgress(visual,open,restAngle) else DuoShadeCurve.presentationProgress(visual,raw,inner,open)
  configure(next,amount,prefs.getFloat("intensity",RenderQuality.DEFAULT_GLASS),inner,rotation,true,visual,false)
  targetAngle=raw
 }
 override fun surfaceCreated(h:SurfaceHolder){
  if(preparedLive())alpha=0f
  if(!preview)MotionGlass.add(motionListener)
  if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_CREATED","view=${width}x${height}; inner=$inner")
  if(!preview){
   GlassFrames.surface(this,surfaceControl)
   if(!preparedStandby && !reflectedCover){
    if(preparedPrimary && FoldingModeSettings.standaloneLiveV2(runtimeSettings))GlassFrames.outputReady()
    else GlassFrames.requestFreshCapture()
   }
   if(!FoldingModeSettings.selectedLiveV3(runtimeSettings) && !reflectedCover && preferences.getBoolean("cover_preview",true) && !preferences.getBoolean("dual",false))PreviewTransition.markAnimation(surfaceControl)
   smoothingMs=FrameSmoothing.sanitize(preferences.getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS))
  openThreshold=preferences.getFloat("open_threshold",172f)
   if(!angleListening){angleListening=true;LiveAngles.add(angleListener)}
  }
  updateBufferSize();preferFastRefresh(true);requestDraw()
  if(!preview){removeCallbacks(clearGuard);postDelayed(clearGuard,100)}
 }
 override fun surfaceChanged(h:SurfaceHolder,format:Int,w:Int,height:Int){
  val changed=w!=outputWidth || height!=outputHeight || format!=outputFormat
  outputWidth=w;outputHeight=height;outputFormat=format
  if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_CHANGED","buffer=${w}x${height}; inner=$inner; changed=$changed; source capture retained",false)
  if(changed){if(preparedPrimary && liveV2)hidePreparedGlass();readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1}
  if(!preview){
   GlassFrames.surface(this,surfaceControl)
   if(!preparedStandby && !reflectedCover){if(preferences.getBoolean("dual",false))GlassFrames.requestFreshCapture() else GlassFrames.outputReady()}
   if(!FoldingModeSettings.selectedLiveV3(runtimeSettings) && !reflectedCover && preferences.getBoolean("cover_preview",true) && !preferences.getBoolean("dual",false))PreviewTransition.markAnimation(surfaceControl)
  }
  preferFastRefresh(true);requestDraw()
 }
 override fun surfaceDestroyed(h:SurfaceHolder){if(preparedPrimary && liveV2)hidePreparedGlass();projectedBlur?.clear();outputWidth=0;outputHeight=0;outputFormat=0;MotionGlass.remove(motionListener);if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_DESTROYED","inner=$inner",false);removeCallbacks(clearGuard);paintedEffect=false;fallback("");readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1;if(angleListening){LiveAngles.remove(angleListener);angleListening=false};targetAngle=Float.NaN;renderedAngle=Float.NaN;lastFrameNanos=0L;choreographer.removeFrameCallback(vsync);frameQueued=false;appliedRate=0f;fastRateWanted=null;if(!preview){PreviewTransition.forgetAnimation(surfaceControl);GlassFrames.surface(this,null)};bitmap=null;frame=null;paint.shader=null;aaNode?.discardDisplayList();aaNode?.setRenderEffect(null);aaNode=null;edgeEffectKey=""}
 /** Reuse the exact shader painter in a normal window View, without attaching this SurfaceView. */
 fun drawEmbedded(canvas:Canvas){drawFrame(canvas)}
 // The outgoing window has already drawn its complete, validated native image.
 // Transparent shader output blends over it directly with the normal SrcOver paint.
 fun drawOverOutgoingImage(canvas:Canvas):Boolean{
  embeddedDrawSucceeded=false
  drawFrame(canvas,backdropDrawn=true)
  return embeddedDrawSucceeded
 }
 fun drawOutgoingShade(canvas:Canvas,raw:Float,visual:Float,inner:Boolean,rotation:Int){
  val prefs=preferences
  val progress=if(inner)DuoShadeCurve.presentationProgress(visual,raw,true,prefs.getFloat("open_threshold",172f)) else visual/90f
  drawFoldShade(canvas,paint,width,height,inner,rotation,progress,prefs.getFloat("intensity",RenderQuality.DEFAULT_GLASS))
 }
 // Opaque B8 composition can paint directly into its window buffer. The
 // transparent screenshot path still needs an isolated layer for CLEAR.
 private var embeddedDrawSucceeded=false
 private val innerBlackPaint=Paint().apply{color=Color.BLACK}
 private val innerFeatherPaint=Paint()
 private var fadeWidth=-1
 private var fadeHeight=-1
 private var fadeRotation=-1
 private lateinit var fadeRegion:FloatArray
 private lateinit var fadeEdge:FloatArray
 private fun prepareInnerFade(rotation:Int){
  if(width==fadeWidth&&height==fadeHeight&&rotation==fadeRotation)return
  fadeRegion=InnerPanelFade.bounds(width,height,rotation)
  fadeEdge=InnerPanelFade.featherBounds(width,height,rotation)
  val g=InnerPanelFade.gradient(width,height,rotation)
  innerFeatherPaint.shader=LinearGradient(g[0],g[1],g[2],g[3],Color.BLACK,Color.TRANSPARENT,Shader.TileMode.CLAMP)
  fadeWidth=width;fadeHeight=height;fadeRotation=rotation
 }
 private fun drawInnerFade(canvas:Canvas,visibility:Float,clipped:Boolean){
  val alpha=((1f-visibility)*255).toInt()
  if(!clipped){
   innerBlackPaint.alpha=alpha
   canvas.drawRect(fadeRegion[0],fadeRegion[1],fadeRegion[2],fadeRegion[3],innerBlackPaint)
  }
  innerFeatherPaint.alpha=alpha
  canvas.drawRect(fadeEdge[0],fadeEdge[1],fadeEdge[2],fadeEdge[3],innerFeatherPaint)
 }
 fun releaseEmbedded(){frame=null;bitmap=null;paint.shader=null;program=null;edgeShader=null;aaNode?.discardDisplayList();aaNode?.setRenderEffect(null);aaNode=null;edgeEffectKey=""}
 /** V2 keeps the reveal transparent over the real app. Only the distorted glass
  * uses a continuously refreshed texture; a missing texture uses live shading. */
 fun drawLiveOverlay(canvas:Canvas,next:GlassFrame?,raw:Float,visual:Float,inner:Boolean,rotation:Int):Boolean{
  check(standardAnimation)
  val prefs=preferences
  configure(next,DuoShadeCurve.presentationProgress(visual,raw,inner,prefs.getFloat("open_threshold",172f)),
   prefs.getFloat("intensity",RenderQuality.DEFAULT_GLASS),inner,rotation,true,visual,false)
  targetAngle=raw
  embeddedDrawSucceeded=true // A transparent endpoint clear is a successful live frame.
  // This producer already cleared the transparent buffer. A second layer would
  // redraw the full panel just to composite it back onto the same clear target.
  drawFrame(canvas,transparentTarget=true)
  if(inner){
   val visibility=InnerPanelFade.visibility(visual)
   if(visibility<1f){
    prepareInnerFade(rotation)
    drawInnerFade(canvas,visibility,clipped=false)
   }
  }
  return embeddedDrawSucceeded
 }
 fun drawTransferPreview(canvas:Canvas,frame:GlassFrame):Boolean{
  return drawComposite(canvas,frame,FoldFrameStyle.STANDARD,fillPreview=true)
 }
 fun drawComposite(canvas:Canvas,backdrop:GlassFrame,style:FoldFrameStyle,fillCoverHinge:Boolean=false,
                   fillPreview:Boolean=false):Boolean{
  if(width<=0||height<=0)return false
  val appPreview=style==FoldFrameStyle.APP_FROST
  val bitmap=backdrop.bitmap
  // The clip, backdrop and shader must describe the same crop for the entire draw.
  val projection=when {
   fillPreview -> LiveMirrorLayout.fill(bitmap.width,bitmap.height,width,height)
   appPreview -> B8PlaceholderPolicy.layout(bitmap.width,bitmap.height,width,height,true)
   HomeProjectionPolicy.project(homeScene||workspaceScene,backdrop.width,backdrop.height,width,height) ->
    HomeProjectionPolicy.layout(bitmap.width,bitmap.height,width,height)
   else -> null
  }
  val fit=projection?:LiveMirrorLayout.contain(bitmap.width,bitmap.height,width,height)
  canvas.drawColor(Color.BLACK);val saved=canvas.save();canvas.clipRect(fit[1],fit[2],fit[1]+backdrop.bitmap.width*fit[0],fit[2]+backdrop.bitmap.height*fit[0]);embeddedDrawSucceeded=false
  try{
   val visibility=if(standardAnimation&&inner&&style==FoldFrameStyle.STANDARD)InnerPanelFade.visibility(hingeAngle) else 1f
   if(visibility<1f)prepareInnerFade(rotation)
   // Clipping the opaque region before the shader skips its texture and blur work.
   if(visibility==0f)canvas.clipOutRect(fadeRegion[0],fadeRegion[1],fadeRegion[2],fadeRegion[3])
   drawPlacedBackdrop(canvas,backdrop,fit)
   drawFrame(canvas,backdrop,fillCoverHinge,projection,appPreview)
   if(visibility<1f)drawInnerFade(canvas,visibility,clipped=visibility==0f)
   return embeddedDrawSucceeded
  }finally{canvas.restoreToCount(saved)}
 }
 private var b8Suppressed=false
 private fun drawFrame(windowCanvas:Canvas?=null,backdrop:GlassFrame?=null,fillCoverHinge:Boolean=false,projection:FloatArray?=null,appPreview:Boolean=false,backdropDrawn:Boolean=false,transparentTarget:Boolean=false){
  if(windowCanvas==null && preparedLive()){
   preferFastRefresh()
   if(preparedStandby)return
  }
  if(windowCanvas==null&&!preview&&!frozen&&!reflectedCover&&B8Presentation.ownsRendering()){
   if(!b8Suppressed&&holder.surface.isValid){
    runCatching{val c=holder.lockHardwareCanvas();try{c.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)}finally{holder.unlockCanvasAndPost(c)}}
    b8Suppressed=true
   }
   return
  }
  b8Suppressed=false
  if((windowCanvas==null && !holder.surface.isValid) || width<=0 || height<=0)return
  runCatching{
   val started=SystemClock.elapsedRealtimeNanos()
   val traceId=HandoffStartupTrace.token()
   updateEffectSettings()
   val canvas=windowCanvas ?: holder.lockHardwareCanvas()
   val lockedAt=SystemClock.elapsedRealtimeNanos()
   val needsClear=backdrop==null&&!backdropDrawn&&!transparentTarget
   val windowSave=if(windowCanvas!=null&&needsClear)canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null) else -1
   var rendered:GlassFrame?=null
   var endpoint=false
   var startupShade=false
   var bridgeDraw=false
   var applyRegionalBlur=false
   projectedDraw=false
   val rendering=profileMode
   val regionalCompositor=(rendering=="system" || rendering=="system_projected") && windowCanvas==null && !preview && !frozen && !reflectedCover && !preparedStandby
   val projectedCompositor=regionalCompositor && rendering=="system_projected"
   if(!regionalCompositor && projectedBlur!=null){projectedBlur?.clear();projectedBlur=null}
   try{
    systemDraw=false
    val compositor=regionalCompositor && rendering=="system"
    if(backdrop!=null)embeddedDrawSucceeded=true
    if(needsClear)canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
    if(windowCanvas==null)canvas.scale(canvas.width.toFloat()/width,canvas.height.toFloat()/height)
    if(diagnosticMode!=0 && windowCanvas==null && !preview && !frozen && display?.displayId==IncomingAnimationFrame.captureDisplay){
     val captured=frame;val current=Point();display?.getRealSize(current)
     if(captured!=null && captured.displayId==display?.displayId && captured.rotation==rotation && LiveAngles.fresh() && LiveAngles.effectAllowed && GlassFramePolicy.usable(captured.stamp,SystemClock.elapsedRealtime(),captured.width,captured.height,current.x,current.y)){
      val seam=RenderQuality.seam(preferences.getFloat("seam_offset",.07f))
      IncomingGhostDiagnostic.draw(canvas,captured,width,height,inner,rotation,seam,diagnosticMode)
     }
     // No shader or normal handoff readiness callbacks in diagnostic draws.
     return@runCatching
    }
    if(reflectedCover){
     canvas.translate(width.toFloat(),0f);canvas.scale(-1f,1f)
     frame?.let{cover->if(PreviewExpansionPolicy.fresh(cover.stamp,SystemClock.elapsedRealtime()))canvas.drawBitmap(cover.bitmap,null,RectF(0f,0f,width.toFloat(),height.toFloat()),basePaint)}
    }
    if(preview && frame!=null)canvas.drawBitmap(frame!!.bitmap,null,RectF(0f,0f,width.toFloat(),height.toFloat()),null)
    if(amount<=.003f || (!preview && (!LiveAngles.poseAvailable() || !LiveAngles.effectAllowed || (!inner && targetAngle<=0f)))){
     paintedEffect=false;fallback("")
     endpoint=!preview && inner && LiveAngles.fresh() && LiveAngles.effectAllowed && targetAngle.isFinite() && targetAngle>=FoldThreshold.sanitize(openThreshold)
     if(endpoint){
      val current=Point();display?.getRealSize(current)
      val content=frame
      if(content!=null && GlassFramePolicy.usable(content.stamp,SystemClock.elapsedRealtime(),content.width,content.height,current.x,current.y))rendered=content else endpoint=false
     }
     return@runCatching
    }
    paintedEffect=true
    val size=captureSize
    if(!preview && !frozen)CoverBridge.size(display,size)
    val live=if(preparedPrimary && liveV2)LiveV2Outgoing.sourceForPrimary(display,frame) else frame
    // Embedded captures are bound to their physical panel by the producer. Only a
    // live SurfaceView needs to resolve its current logical display for this check.
    val panelId=if(!preview && !frozen)CoverBridge.identity(display) else ""
    val rejection=when {
     live==null -> "no capture delivered"
     preview || frozen -> ""
     !PanelIdentityPolicy.known(panelId) -> "display identity unavailable or stale"
     liveV2 && PanelIdentity.nativeSlot(panelId).let{it>=0 && (it==1)!=inner} -> "renderer belongs to other panel"
     live.displayId>=0 && live.displayId!=display?.displayId -> "logical display mismatch"
     live.physicalId!=panelId -> "physical display mismatch: capture=${live.physicalId} target=$panelId"
     live.rotation!=rotation -> "capture rotation mismatch"
     !GlassFramePolicy.usable(live.stamp,SystemClock.elapsedRealtime(),live.width,live.height,size.x,size.y) -> "capture stale or wrong display size"
     else -> ""
    }
    val liveValid=live!=null && rejection.isEmpty()
    if(compositor && projectedBlur?.unavailable!=true && (!liveV2||liveValid)){
     applyRegionalBlur=true
     systemDraw=true;fallback("")
     if(liveValid)rendered=live
     // Transparent buffer lets the compositor blur underlying app content.
     // Valid capture remains required by the existing handoff readiness protocol.
     return@runCatching
    }
    val bridge=if(!peerMode && !liveV2 && !liveValid && !preview && !frozen && !inner && !reflectedCover && display?.displayId==0 && !preferences.getBoolean("dual",false))CoverBridge.forDisplay(display) else null
    val f=if(liveValid)live else bridge
    val fresh=liveValid || bridge!=null
    val shader=program
    if(fresh && shader!=null && f!=null){
     fallback("")
     val rawOutgoing=f.levels.isEmpty() && ((standardAnimation && (backdropDrawn || backdrop!=null && projection!=null)) ||
         (preparedPrimary && liveV2 && f===LiveV2Outgoing.startupFrame && LiveV2Outgoing.earlyHandoff))
     if(bitmap!==f.bitmap){
      bitmap=f.bitmap
      val content=BitmapShader(f.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{setFilterMode(BitmapShader.FILTER_MODE_LINEAR)}
      shader.setInputShader("content",content)
      var level=f.bitmap
      for(i in 1..7){
       if(rawOutgoing){
        shader.setInputShader("mip$i",content)
        continue
       }
       level=f.levels.getOrNull(i-1) ?: Bitmap.createScaledBitmap(level,maxOf(1,level.width/2),maxOf(1,level.height/2),true)
       val map=BitmapShader(level,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
       map.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
       mipMatrix.setScale(f.bitmap.width.toFloat()/level.width,f.bitmap.height.toFloat()/level.height)
       map.setLocalMatrix(mipMatrix)
       shader.setInputShader("mip$i",map)
      }
     }
     val fallback=projection==null && inner && f.width.toFloat()/f.height<.7f
     // Legacy cover mirrors also fill their destination.
     val fit=projection?:if(!inner && minOf(f.width,f.height).toFloat()/maxOf(f.width,f.height)>.7f)
      LiveMirrorLayout.fill(f.bitmap.width,f.bitmap.height,width,height) else null
     val projected=fit!=null
     val scale=fit?.get(0) ?: if(fallback)minOf(width.toFloat()/f.bitmap.width,height.toFloat()/f.bitmap.height) else 0f
     val ew=if(fallback || projected)f.bitmap.width*scale else width.toFloat();val eh=if(fallback || projected)f.bitmap.height*scale else height.toFloat()
     blurStrengthUniform.set(shader,if(rawOutgoing)0f else profileBlur*f.blurRadiusScale)
     fillCoverHingeUniform.set(shader,if(fillCoverHinge)1f else 0f)
     appPreviewUniform.set(shader,if(appPreview)1f else 0f)
     opaqueContentUniform.set(shader,if(opaqueContent)1f else 0f)
     texSizeUniform.set(shader,f.bitmap.width.toFloat(),f.bitmap.height.toFloat())
     originUniform.set(shader,if(fallback)width-ew else 0f,if(fallback)(height-eh)/2f else 0f)
     sampleScaleUniform.set(shader,if(projected)width/ew else 1f,if(projected)height/eh else 1f)
     if(ScreenshotMotionPolicy.usesMotion(standardAnimation,backdrop!=null,preview,frozen))MotionGlass.offset(rotation,motionOffset,inner || reflectedCover) else {motionOffset[0]=0f;motionOffset[1]=0f}
     motionOffsetUniform.set(shader,motionOffset[0],motionOffset[1])
     sampleOffsetUniform.set(shader,if(fit!=null)-fit[1]/ew else 0f,if(fit!=null)-fit[2]/eh else 0f)
     extentUniform.set(shader,if(projected)width.toFloat() else ew,if(projected)height.toFloat() else eh);progressUniform.set(shader,amount.coerceIn(0f,1f));intensityUniform.set(shader,if(regionalCompositor)0f else intensity)
     // Inner progress already includes the user's fully-open threshold (default 172°).
     val radians=if(inner) amount.coerceIn(0f,1f)*(Math.PI.toFloat()/2f) else
      Math.PI.toFloat()-(if(hingeAngle.isFinite())hingeAngle.coerceIn(0f,180f) else amount*110f)*(Math.PI.toFloat()/180f)
     foldRadiansUniform.set(shader,radians)
     fallbackUniform.set(shader,if(fallback)1f else 0f)
     if(shaderRotation!=rotation){
      shader.setFloatUniform("horizontal",if(rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_270)1f else 0f)
      shader.setFloatUniform("reverse",if(rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_180)1f else 0f)
      shaderRotation=rotation
     }
     paint.shader=shader
     if(transparentTarget && inner && !fallback && !projected && profileAaMode != 1)
      drawVisibleInnerGlass(canvas)
     else drawGlass(canvas,if(appPreview)0 else profileAaMode,profileAaStrength)
     if(regionalCompositor)applyRegionalBlur=true
     if(bridge!=null){
      bridgeDraw=true
      HandoffStartupTrace.event("BRIDGE_DRAW","outgoing=${bridge.physicalId}; cover view=${width}x${height}; temporary projected glass")
     }
     if(bridge==null && !preview && !frozen && f.width==size.x && f.height==size.y && (inner || (width==size.x && height==size.y)))rendered=f
    }else{
     fallback(if(shader==null)"shader unavailable" else rejection.ifEmpty{"capture stale or wrong display size"})
     if(liveV2 || peerMode){paintedEffect=false;return@runCatching} // The prepared surface checks native shade eligibility at submission.
     // Legacy glass uses its graduated fallback until a matching capture arrives.
     drawFoldShade(canvas,paint,width,height,inner,rotation,amount,intensity)
    }
   }finally{
    // Synchronize the owned blur child with the projected buffer, including clear/fallback frames.
    if(regionalCompositor){
     val quality=preferences
     val progress=if(inner)amount else if(hingeAngle.isFinite())hingeAngle/90f else amount*110f/90f
     val regions=if(applyRegionalBlur)CompositorBlurRegions.build(canvas.width,canvas.height,inner,rotation,progress,quality.getFloat("notification_blur_radius",250f)*canvas.width/width.toFloat(),intensity) else emptyArray<FloatArray>()
     if(quality.getBoolean("notification_blur_solid_mask",false))regions.forEach{it[1]=1f}
     val blur=projectedBlur ?: ProjectedSystemGlassBlur(context).also{projectedBlur=it}
     val accepted=blur.apply(surfaceControl,canvas.width,canvas.height,display,regions){applyTransactionToFrame(it)}
     projectedDraw=projectedCompositor && accepted && applyRegionalBlur
     if(systemDraw && !accepted){systemDraw=false;rendered=null}
    }
    // Successful rendering (including system blur with validated capture) or endpoint clear qualifies.
    // Attach before posting this buffer. A fallback draw never sends readiness.
    if(windowCanvas==null){
     val earlyPrepared=preparedPrimary && liveV2 && LiveV2Outgoing.earlyHandoff
     var mayReveal=!earlyPrepared
     try{
      if(bridgeDraw && bridgeDiagnosticEpisode!=traceId){
       bridgeDiagnosticEpisode=traceId
       val bridgeGeneration=readinessGeneration
       try{SurfaceControl.Transaction().use { t ->
        t.addTransactionCommittedListener(context.mainExecutor){
         val valid=bridgeGeneration==readinessGeneration && holder.surface.isValid && HandoffStartupTrace.token()==traceId
         if(!valid && bridgeDiagnosticEpisode==traceId)bridgeDiagnosticEpisode=0
         HandoffStartupTrace.event(if(valid)"BRIDGE_COMMIT" else "BRIDGE_INVALIDATED","temporary outgoing projection; not fresh destination content",id=traceId)
        }
        applyTransactionToFrame(t)
       }}catch(e:Exception){bridgeDiagnosticEpisode=0;HandoffStartupTrace.event("BRIDGE_COMMIT_ERROR",e.javaClass.simpleName,id=traceId)}
      }
      val valid=validatePreparedFrame(rendered,endpoint,canvas)
      if(!valid){
       rendered=null
       startupShade=earlyPrepared && drawStartupShade(canvas)
       paintedEffect=startupShade
      }
      mayReveal=!earlyPrepared || valid || startupShade
      if(!bridgeDraw)startupFrame(rendered,endpoint,traceId);if(rendered!=null || endpoint)trackReadyFrame(rendered,endpoint)}finally{
      val posting=SystemClock.elapsedRealtimeNanos()
      if(!mayReveal)hidePreparedGlass()
      holder.unlockCanvasAndPost(canvas)
      postedStartupShade=startupShade
      if(revealPreparedDraw && !preparedStandby && mayReveal){revealPreparedDraw=false;alpha=1f;HandoffStartupTrace.event("PREPARED_RENDERER_POST","inner=$inner; view=${width}x${height}; first active buffer posted; not commit proof",false)}
      if(earlyPrepared && !endpoint && !bridgeDraw && mayReveal)rendered?.let{LiveV2Outgoing.primaryFramePosted(it,display,inner,hingeAngle)}
      if(traceId!=0 && !preparedStandby && !preview && !frozen && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event(if(bridgeDraw)"BRIDGE_POST" else if(rendered!=null && HandoffStartupTrace.matches(traceId,rendered))"GLASS_POST" else "NON_GLASS_POST","lockMs=${(lockedAt-started)/1000000}; drawAndReadinessMs=${(posting-lockedAt)/1000000}; postMs=${(SystemClock.elapsedRealtimeNanos()-posting)/1000000}",id=traceId)
     }
    }else if(windowSave>=0)canvas.restoreToCount(windowSave)
    // Embedded Duo paints are not surface submissions, and secondary/reflected
    // painters must not be pooled with the primary surface's frame rate.
    if(windowCanvas==null && !preparedStandby && !preview && !frozen && !reflectedCover && display?.displayId==0 && amount>.0001f){
     val submittedAt=SystemClock.elapsedRealtimeNanos()
     val telemetryPrefs=preferences
     if(!telemetryPrefs.getBoolean("dual",false) &&
        !FoldingModeSettings.coordinatedSnapshots(runtimeSettings))
      FrameTelemetry.record(inner,this,submittedAt,submittedAt-started,appliedRate,
       liveV2 && !endpoint && !bridgeDraw && rendered?.displayId==0,startupShade)
    }
   }
   embeddedDrawSucceeded=true
  }.onFailure{embeddedDrawSucceeded=false;readinessGeneration++;readinessPending=false;RecoveryLog.add("Glass draw error: ${it.javaClass.simpleName}: ${it.message}")}
 }
}

internal fun GlassFrame.fitsPeer(display:Display?,w:Int,h:Int):Boolean =
 display!=null && RemapFramePolicy.fitsPanel(physicalId,PanelIdentity.identity(display),width,height,w,h,rotation,display.rotation)

/** Draw a complete captured backdrop before the effect. Shader cutouts, the clean
 * inner half and a zero-effect frame must reveal this capture, never the live app.
 * Black also covers any letterbox or transparent pixels in the captured bitmap. */
internal fun drawScreenshotBackdrop(canvas:Canvas,frame:GlassFrame,width:Int,height:Int,fillPlaceholder:Boolean=false){
 canvas.drawColor(Color.BLACK)
 val fit=B8PlaceholderPolicy.layout(frame.bitmap.width,frame.bitmap.height,width,height,fillPlaceholder)
 drawPlacedBackdrop(canvas,frame,fit)
}
private fun drawPlacedBackdrop(canvas:Canvas,frame:GlassFrame,fit:FloatArray){
 val right=fit[1]+frame.bitmap.width*fit[0];val bottom=fit[2]+frame.bitmap.height*fit[0]
 canvas.drawBitmap(frame.bitmap,null,RectF(fit[1],fit[2],right,bottom),screenshotBackdropPaint)
}
private val screenshotBackdropPaint=Paint(Paint.FILTER_BITMAP_FLAG)

/** The outgoing screenshot uses one opaque window buffer: captured backdrop and
 * distorted content come from the same frame. The detached shader painter's CLEAR
 * and cutouts are isolated in its saveLayer, so they cannot erase the backdrop.
 * No child SurfaceView is attached to this window. Normal live mode is unchanged. */
internal class ScreenshotGlassView(context:Context):View(context){
 private val painter=FrostSurface(context)
 private var frame:GlassFrame?=null
 private val peerMode=FoldingModeSettings.selectedLiveV3(RuntimeSettings.get(context))
 private var stamp=0L
 private var loggedStamp=0L
 private var loggedAt=0L
 private val freshness=object:Runnable{override fun run(){invalidate();postDelayed(this,100)}}
 init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS}
 fun configure(frame:GlassFrame,amount:Float,intensity:Float,inner:Boolean,rotation:Int,angle:Float){
  this.frame=frame;stamp=frame.stamp
  if(peerMode || HandoffVisualPolicy.ANIMATION_ENABLED)painter.configure(frame,amount,intensity,inner,rotation,true,angle,true)
  postInvalidateOnAnimation()
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);painter.layout(0,0,w,h)}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas)
  val content=frame ?: return
  if(peerMode){
   if(!content.fitsPeer(display,width,height))return
   drawPlacedBackdrop(canvas,content,B8PlaceholderPolicy.layout(content.bitmap.width,content.bitmap.height,width,height,false))
  }else drawScreenshotBackdrop(canvas,content,width,height)
  if(peerMode)painter.drawOverOutgoingImage(canvas) else if(HandoffVisualPolicy.ANIMATION_ENABLED)painter.drawEmbedded(canvas)
  if(peerMode)HandoffFrames.peerDrawn(this,content)
  if(stamp!=loggedStamp && (loggedAt==0L || SystemClock.elapsedRealtime()-loggedAt>=1000L)){loggedStamp=stamp;loggedAt=SystemClock.elapsedRealtime();RecoveryLog.add("Screenshot composite drawn; plain coverage=${!HandoffVisualPolicy.ANIMATION_ENABLED}; D${display?.displayId}; size=${width}x$height; capture=$stamp; hardware=${canvas.isHardwareAccelerated}")}
 }
 override fun onAttachedToWindow(){super.onAttachedToWindow();post(freshness)}
 override fun onDetachedFromWindow(){removeCallbacks(freshness);super.onDetachedFromWindow()}
}
