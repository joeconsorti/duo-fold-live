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
 uniform float liquid;
 uniform float lgBevel;    // width of the refraction band (1 = default)
 uniform float lgStrength; // how much the band bends the picture (1 = default)
 uniform float lgCorner;   // 0 = sharp corners, 1 = fully rounded corners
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
 // Smooth, non-repeating flow field made of warped sine waves (no grid, so no blocky cells).
 // Content refracted from beyond the panel edge is mirrored back in, not smeared from the border row.
 float2 lgMir(float2 u){return clamp(float2(1.0)-abs(float2(1.0)-abs(u)),float2(0.0),float2(1.0));}
 float2 lgFlow(float2 q,float t){
  float2 w=float2(sin(q.y*1.9+t*1.3)+0.5*sin(q.x*2.7-t),cos(q.x*1.6-t*0.9)+0.5*cos(q.y*2.9+t*1.7));
  q+=0.6*w;
  return float2(sin(q.x*1.3+q.y*2.1+t)+0.6*sin(q.y*3.1-q.x*1.1-t*1.4),cos(q.y*1.2-q.x*2.3-t*0.8)+0.6*cos(q.x*3.3+q.y*0.9+t*1.1))*0.5;
 }
 // Soft round "drops" of glass scattered at random (one jittered drop per cell, gaussian profile).
 // Returns (offset.xy toward the drop centre = magnifying lens, height gradient.xy).
 float4 lgDrops(float2 q){
  float2 id0=floor(q);
  float2 off=float2(0.0);
  float2 grad=float2(0.0);
  for(int j=-1;j<=1;j++){
   for(int i=-1;i<=1;i++){
    float2 id=id0+float2(float(i),float(j));
    float2 r=fract(sin(float2(dot(id,float2(127.1,311.7)),dot(id,float2(269.5,183.3))))*43758.5453);
    float amp=step(0.3,r.y)*(0.55+0.45*r.y);
    float2 c=id+0.5+(r-0.5)*0.55;
    float rad=0.30+0.22*r.x;
    float2 dq=q-c;
    float g=exp(-dot(dq,dq)/(rad*rad))*amp;
    off+=-dq*g*1.3;
    grad+=-2.0*dq/(rad*rad)*g;
   }
  }
  return float4(off,grad);
 }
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
  // The real hinge shows a visible gap long before the screen reacts, because the pose starts very flat.
  // Lead the first degrees of the motion (ease-out); both ends of the range stay exactly where they were.
  {
   float pr0=inner>0.5 ? a/1.570796327 : (3.141592654-a)/1.570796327;
   if(pr0>0.0 && pr0<1.0){
    float pr1=1.0-pow(1.0-pr0,1.0);
    a=inner>0.5 ? pr1*1.570796327 : 3.141592654-pr1*1.570796327;
   }
  }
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
  // Smoke and blur lead the motion (they appear together with the gap); the geometry itself follows the real angle.
  float motionL=smoothstep(0.0,1.0,1.0-pow(1.0-clamp(shaderProgress,0.0,1.0),1.6));
  // Keep the 72 source-pixel reference radius, including the image's black margins.
  float shadeEdge=windowReveal>0.5 ? windowShadeEdge(axis,inner,fallback) : edge;
  float blurEdge=shadeEdge;
  if(inner>0.5 && fallback<0.5)blurEdge=(shadeEdge+2.0*seamOffset)/(1.0+2.0*seamOffset);
  if(reflectedCover>0.5)blurEdge=max(blurEdge,(2.0*seamOffset-axis)/(1.0+2.0*seamOffset));
  float radius=72.0*motionL*pow(clamp(blurEdge,0.0,1.0),1.35);
  radius*=blurStrength*(inner>0.5?1.25:1.0);
  // Liquid Glass (parts 1 to 3 below): Copyright (c) 2026 3n1r0pia. Original work, written first for this app's
  // Glass Lab and then adapted by the same author for Folio. Authorship stays with 3n1r0pia; see THIRD_PARTY_NOTICES.md.
  // Liquid Glass, part 1: a lens at the panel borders. Content near the free edge and the
  // top/bottom borders is pulled inward (magnified), growing with the fold. liquid=0 changes nothing.
  // On the cover the fold progress only reaches full strength right at the display handoff, so
  // the effect there is brought in earlier and its rim is a little wider.
  float lgDrive=inner>0.5?motion:smoothstep(0.0,0.3,shaderProgress);
  float lgL=liquid*lgDrive;
  float lgBend=0.0;
  float2 lgDir=float2(0.0);
  // All Liquid Glass displacement goes here and only moves where the COLOR is read from.
  // The coverage (the silhouette of the panel) is always computed from the undisplaced sourceUV,
  // so the borders stay exactly where they were and perfectly straight.
  float2 lgOff=float2(0.0);
  float lgFree=1.0-clamp(shadeEdge,0.0,1.0);
  float lgTop=min(across,1.0-across);
  // (Removed 2026-12-02: wavy patches lgFlow/lgPatch/lgMask were computed per pixel but never used.)
  if(lgL>0.001){
   // Bubble-like bevel: a circular profile, gentle inside and steep right at the border, like the edge of a glass dome.
   float lgPA=1.0-clamp(lgFree/(0.16*max(lgBevel,0.05)),0.0,1.0);
   float bendA=1.0-sqrt(max(1.0-lgPA*lgPA,0.0));
   float lgTopSide=across<0.5?1.0:0.0; // the top edge is over smooth wallpaper, so its lens is wider and stronger
   float lgPB=1.0-clamp(lgTop/(mix(0.125,0.135,lgTopSide)*max(lgBevel,0.05)),0.0,1.0);
   float bendB=(1.0-sqrt(max(1.0-lgPB*lgPB,0.0)))*mix(1.0,1.1,lgTopSide);
   float signAxis=inner>0.5?1.0:-1.0;
   float signAcross=across<0.5?1.0:-1.0;
   // Corners: where the free edge and the top/bottom border meet, the two pulls are blended softly
   // (as in Folio's LiquidGlassRim) instead of taking max(), which drew a diagonal crease.
   // The direction is weighted by how deep the pixel is in each border (squared), and the strength
   // is a smooth union (4-norm) of the two bevels, so the passage between the borders is continuous.
   // lgCorner still blends toward the old circular corner.
   float lgWA=lgPA*lgPA;
   float lgWB=lgPB*lgPB;
   float2 lgN=float2(lgWA,lgWB);
   lgN=lgN/(length(lgN)+0.0001);
   float bendA2=bendA*bendA;
   float bendB2=bendB*bendB;
   float lgSoft=sqrt(sqrt(bendA2*bendA2+bendB2*bendB2));
   float2 lgRound=float2(bendA,bendB);
   lgRound=lgRound/max(1.0,length(lgRound));
   float2 lgV=mix(lgN*lgSoft,lgRound,clamp(lgCorner,0.0,1.0));
   lgDir=float2(signAxis*lgV.x,signAcross*lgV.y)*0.115*lgStrength*lgL;
   lgBend=mix(lgSoft,min(length(float2(bendA,bendB)),1.0),clamp(lgCorner,0.0,1.0));
   lgOff+=horizontal>0.5?lgDir.yx:lgDir;
   // (Removed 2026-12-02: part 1b travelling band and part 1c lgDrops were disabled in v6 — their
   // offsets were 0 — but lgDrops' 3x3 loop and the band math still ran for every pixel.)
  }
  // The refracted border stays crisp: no blur right where the lens bends the picture.
  radius*=1.0-0.85*clamp(lgBend,0.0,1.0)*clamp(lgL,0.0,1.0);
  float2 footprint=max((0.5+aaStrength)/texSize,float2(radius)*0.75/texSize);
  half3 color=half3(0);
  float support=0.0;
  if(radius<0.01){
   float2 coverage=smoothstep(-footprint,footprint,sourceUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sourceUV));
   support=coverage.x*coverage.y;
   color=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgOff)*texSize,0.0)*half(support);
  }else if(lightBlur>0.5){
   float2 coverage=smoothstep(-footprint,footprint,sourceUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sourceUV));
   support=coverage.x*coverage.y;
   color=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgOff)*texSize,log2(max(1.0,radius)))*half(support);
  }else{
  for(int y=-2;y<=2;y++) {
   for(int x=-2;x<=2;x++) {
    float wx=x==0?6.0:(abs(float(x))==1.0?4.0:1.0);
    float wy=y==0?6.0:(abs(float(y))==1.0?4.0:1.0);
    float2 sampleUV=sourceUV+float2(float(x),float(y))*radius/texSize;
    float2 coverage=smoothstep(-footprint,footprint,sampleUV)*(1.0-smoothstep(1.0-footprint,1.0+footprint,sampleUV));
    float weight=coverage.x*coverage.y*wx*wy/256.0;
    support+=weight;
    color+=sampleLevel(lgMir(clamp(sampleUV,float2(0),float2(1))+lgOff)*texSize,log2(max(1.0,radius)))*half(weight);
   }
  }
  }
  // Rounded window: lgCorner also rounds the corners of the moving panel itself (0 = square,
  // 1 = radius of 9% of the short side). Computed on the undisplaced sourceUV like the coverage,
  // and folded into support so the backdrop fill and the glass rim follow the rounded shape.
  float winR=clamp(lgCorner,0.0,1.0)*0.09*min(texSize.x,texSize.y);
  if(winR>0.5){
   float2 winQ=sourceUV*texSize-texSize*0.5;
   float2 winD=abs(winQ)-(texSize*0.5-float2(winR));
   float winSd=length(max(winD,float2(0.0)))+min(max(winD.x,winD.y),0.0)-winR;
   float winAa=0.5+aaStrength+radius*0.75;
   float winMask=1.0-smoothstep(-winAa,winAa,winSd);
   support*=winMask;
   color*=half(winMask);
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
  // Liquid Glass, part 2: slight color dispersion along the lens edges.
  float lgVisible=(appPreview>0.5||fillCoverHinge>0.5)?1.0:clamp(support,0.0,1.0);
  if(lgL>0.001 && lgBend>0.02){
   float2 dd=lgDir;
   if(horizontal>0.5)dd=dd.yx;
   dd=dd/(length(dd)+0.00001)*0.022*lgL*lgBend;
   float lodv=log2(max(1.0,radius));
   half3 cm=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgOff)*texSize,lodv);
   half3 cr=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgOff+dd)*texSize,lodv);
   half3 cb=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgOff-dd)*texSize,lodv);
   half w=half(clamp(lgBend,0.0,1.0)*0.8*lgVisible);
   color.r+=(cr.r-cm.r)*w;
   color.b+=(cb.b-cm.b)*w;
  }
  float darkening=windowShadeAmount(motionL,shadeEdge,intensity);
  color*=half(1.0-darkening);
  // Liquid Glass, part 3: bright rim, moving glint and a little extra color inside the glass.
  if(lgL>0.001){
   float rimLine=1.0-smoothstep(0.0,inner>0.5?0.02:0.035,lgFree);
   float rimGlow=exp(-lgFree*16.0);
   float topLine=1.0-smoothstep(0.0,0.018,lgTop);
   float sheen=0.2+0.8*clamp(1.0-0.5*uv.x-0.5*uv.y,0.0,1.0); // light comes from the top-left, fades toward the bottom-right
   float glintPos=0.2+0.6*shaderProgress;
   float glintD=(shadeEdge-glintPos)*5.0;
   float glint=exp(-glintD*glintD);
   float spec=(0.55*rimLine+0.08*rimGlow+0.5*topLine)*sheen;
   float vib=smoothstep(0.0,0.6,shadeEdge);
   half lum=dot(color,half3(0.299,0.587,0.114));
   float lgInner=inner>0.5?0.35:1.0; // the inner panel keeps the original depth shading; glass touches it much less
   color=mix(half3(lum),color,half(1.0+0.35*lgL*vib*lgInner));
   color+=half3(half(spec*0.42*lgL*lgVisible))+half3(half(glint*0.07*lgL*lgVisible*lgInner));
   // Frosted glass: soft white haze that thickens toward the rim, plus a faint pink/cyan tint on the rim.
   float lgBandH=clamp(exp(-lgFree*9.0)+0.5*exp(-lgTop*14.0),0.0,1.0);
   float lgHaze=clamp(lgL*lgVisible*(0.04+0.025*rimGlow)*lgInner*(0.15+0.85*lgBandH),0.0,0.5);
   half3 lgLight=clamp(color*1.35+half3(0.06),half3(0.0),half3(1.0)); // veil takes the wallpaper's own colour, not white
   color=mix(color,lgLight,half(lgHaze*3.0));
   // Rim light takes its colour from the wallpaper behind (brightened, more saturated), never a fixed tint.
   // The lit colours of the wallpaper (reds, oranges, pinks...) glow along the rim, like Apple's glass
   // picking up the bright things next to its edge; neutral/dark areas stay quiet.
   float lgBand=clamp(exp(-lgFree*9.0)+0.5*exp(-lgTop*14.0),0.0,1.0);
   half3 lgSat=mix(half3(lum),color,half(2.4));
   half lgChroma=half(clamp((max(color.r,max(color.g,color.b))-min(color.r,min(color.g,color.b)))*2.2,0.0,1.0));
   half3 lgRimCol=clamp(lgSat*1.35+half3(0.04),half3(0.0),half3(1.0));
   color=mix(color,lgRimCol,half(lgBand*lgL*lgVisible)*(0.25+0.55*lgChroma));
   // Ray-traced look: the bright colours just inside the glass are mirrored onto its border line.
   // As in Folio's LiquidGlassRim, the extra texture read is done only inside the thin rim band:
   // where lgThin < 0.004 the blend weight is below about 1/255 (invisible), so it is skipped.
   float lgThin=clamp(exp(-lgFree*28.0)+0.7*exp(-lgTop*34.0),0.0,1.0);
   if(lgThin>0.004){
    float2 lgIn=lgDir;
    if(horizontal>0.5)lgIn=lgIn.yx;
    lgIn=lgIn/(length(lgIn)+0.00001);
    half3 lgRefl=sampleLevel(lgMir(clamp(sourceUV,float2(0),float2(1))+lgIn*0.07)*texSize,3.0);
    half lgRl=dot(lgRefl,half3(0.299,0.587,0.114));
    half3 lgReflCol=clamp(mix(half3(lgRl),lgRefl,half(2.6))*1.5,half3(0.0),half3(1.0));
    half lgReflChroma=half(clamp((max(lgRefl.r,max(lgRefl.g,lgRefl.b))-min(lgRefl.r,min(lgRefl.g,lgRefl.b)))*2.5,0.0,1.0));
    color=mix(color,lgReflCol,half(lgThin*lgL*lgVisible*0.8*sheen+lgThin*lgL*lgVisible*0.2)*lgReflChroma);
   }
   color=clamp(color,half3(0.0),half3(1.0));
  }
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
 val coordinatedSnapshot=context.getSharedPreferences("standalone",0).let{it.getBoolean("b8_snapshot_test",false)&&it.getBoolean("live_b8_enabled",false)&&!it.getBoolean("dual",false)}
 val running=!coordinatedSnapshot && frozenFrame==null && amount>.003f && LiveAngles.fresh()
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
internal class FrostSurface(context:Context,private val preview:Boolean=false,private val reflectedCover:Boolean=false,private val standardAnimation:Boolean=false,private val homeScene:Boolean=false,private val workspaceScene:Boolean=false,preparedProgram:RuntimeShader?=null):SurfaceView(context),SurfaceHolder.Callback {
 private val projectedBlur=ProjectedSystemGlassBlur(context)
 private var projectedDraw=false
 private var systemDraw=false
 private var revealPreparedDraw=false
 var preparedStandby=false
  set(value){if(field!=value){field=value;if(value){projectedBlur.clear()};alpha=0f;revealPreparedDraw=!value;readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1}}
 private var hingeAngle=Float.NaN
 private var targetAngle=Float.NaN
 private var renderedAngle=Float.NaN
 private var lastFrameNanos=0L
 private var angleListening=false
 private var paintedEffect=false
 private var fallbackReason=""
 private fun fallback(reason:String){if(reason!=fallbackReason){if(!inner)CoverStartupTrace.event("FALLBACK ${reason.ifEmpty{"cleared"}}; angle=$targetAngle; amount=$amount");if(reason.isNotEmpty() || fallbackReason.isNotEmpty())RecoveryLog.add("Glass fallback ${if(inner) "inner" else "cover"}: ${reason.ifEmpty{"cleared"}}; angle=$targetAngle; amount=$amount");fallbackReason=reason}}
 private val clearGuard=object:Runnable{override fun run(){
  if(!holder.surface.isValid)return
  if(paintedEffect && (!LiveAngles.fresh() || !LiveAngles.effectAllowed || (!inner && targetAngle<=0f))){
   amount=0f;renderedAngle=Float.NaN;requestDraw()
  }
  postDelayed(this,100)
 }}
 private var openThreshold=172f
 private var smoothingMs=FrameSmoothing.DEFAULT_MS
 private var bufferWidth=0;private var bufferHeight=0
 private var motionResolution=RenderQuality.DEFAULT_RESOLUTION
 private var resolutionPinned=false
 private fun selectMotionResolution(angle:Float){
  if(standardAnimation || preview)return // Coordinated renderers pin both panels at session start.
  if(!angle.isFinite())return
  val moving=angle>2f && angle<openThreshold
  if(moving && !resolutionPinned){motionResolution=AdaptiveResolution.beginAnimation(context.getSharedPreferences("standalone",0));resolutionPinned=true;updateBufferSize()}
  if(!moving)resolutionPinned=false
 }
 private var outputWidth=0;private var outputHeight=0;private var outputFormat=0
 private fun updateBufferSize(){
  if(preview || width<=0 || height<=0)return
  val prefs=context.getSharedPreferences("standalone",0)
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
 private val motionListener:()->Unit={if(!preparedStandby && !preview && !frozen)requestDraw()}
 private var program:RuntimeShader?=null
 private val aaNode=RenderNode("Duo edge AA layer")
 private var edgeShader:RuntimeShader?=null
 private var edgeEffectKey=""
 private fun drawGlass(canvas:Canvas,mode:Int,strength:Float){
  if(mode!=1){canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint);return}
  try{
   val filter=edgeShader ?: RuntimeShader(AntiAliasShader.source).also{edgeShader=it}
   val px=width.toFloat()/canvas.width;val py=height.toFloat()/canvas.height
   val key="$px:$py:$strength"
   if(key!=edgeEffectKey){filter.setFloatUniform("aaStrength",strength);filter.setFloatUniform("aaPixelSize",px,py);aaNode.setRenderEffect(RenderEffect.createRuntimeShaderEffect(filter,"rendered"));edgeEffectKey=key}
   aaNode.setPosition(0,0,width,height)
   val recorded=aaNode.beginRecording(width,height)
   try{recorded.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)}finally{aaNode.endRecording()}
   canvas.drawRenderNode(aaNode)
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
 private fun startupFrame(rendered:GlassFrame?,endpoint:Boolean,id:Int){
  if(preparedStandby || preview || frozen || reflectedCover || display?.displayId!=0)return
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
    val dt=if(lastFrameNanos==0L)8.33f else ((now-lastFrameNanos)/1_000_000f).coerceIn(1f,50f)
    renderedAngle=FrameSmoothing.start(renderedAngle,targetAngle,inner,context.getSharedPreferences("standalone",0).getBoolean("window_reveal_v2",true),context.getSharedPreferences("standalone",0).getBoolean("startup_easing",true))
    renderedAngle=FrameSmoothing.step(renderedAngle,targetAngle,dt,smoothingMs)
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
 private fun preferFastRefresh(){
  val rate=display?.supportedModes?.filter{it.physicalWidth==display?.mode?.physicalWidth && it.physicalHeight==display?.mode?.physicalHeight}?.maxOfOrNull{it.refreshRate}?.coerceAtMost(120f) ?: 60f
  if(rate!=appliedRate && holder.surface.isValid)runCatching{holder.surface.setFrameRate(rate,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);appliedRate=rate}
 }
 init{setZOrderOnTop(true);holder.setFormat(PixelFormat.TRANSLUCENT);holder.addCallback(this);importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  try{program=preparedProgram?:RuntimeShader(DuoGlassShader.source)}catch(e:Exception){RecoveryLog.add("Glass shader compilation failed: ${e.message}")}
 }
 fun configure(next:GlassFrame?,amount:Float,intensity:Float,inner:Boolean,rotation:Int,frozen:Boolean=false,angle:Float=Float.NaN,opaqueContent:Boolean=false,diagnosticMode:Int=0){if(this.inner!=inner){
   readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1
   bitmap=null
  }
  if(angle.isFinite() && (preparedStandby || revealPreparedDraw))targetAngle=angle
  this.diagnosticMode=diagnosticMode;this.opaqueContent=ScreenshotRenderPolicy.opaqueEffect(standardAnimation,opaqueContent);this.hingeAngle=angle;this.frozen=frozen;frame=next;this.amount=amount;this.intensity=intensity;this.inner=inner;this.rotation=rotation
  smoothingMs=FrameSmoothing.sanitize(context.getSharedPreferences("standalone",0).getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS))
  openThreshold=context.getSharedPreferences("standalone",0).getFloat("open_threshold",172f)
  selectMotionResolution(angle)
  requestDraw()}
 // Same shader/uniform/settings code as normal Windowed Glass. Only its texture is retained.
 fun configureStandardSnapshot(next:GlassFrame,raw:Float,visual:Float,inner:Boolean,rotation:Int){
  check(standardAnimation)
  val prefs=context.getSharedPreferences("standalone",0)
  configure(next,DuoShadeCurve.presentationProgress(visual,raw,inner,prefs.getFloat("open_threshold",172f)),
   prefs.getFloat("intensity",RenderQuality.DEFAULT_GLASS),inner,rotation,true,visual,false)
  targetAngle=raw
 }
 override fun surfaceCreated(h:SurfaceHolder){
  if(!preview)MotionGlass.add(motionListener)
  if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_CREATED","view=${width}x${height}; inner=$inner")
  if(!preview){
   GlassFrames.surface(this,surfaceControl)
   if(!preparedStandby && !reflectedCover)GlassFrames.requestFreshCapture()
   if(!reflectedCover && context.getSharedPreferences("standalone",0).getBoolean("cover_preview",true) && !context.getSharedPreferences("standalone",0).getBoolean("dual",false))PreviewTransition.markAnimation(surfaceControl)
   smoothingMs=FrameSmoothing.sanitize(context.getSharedPreferences("standalone",0).getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS))
  openThreshold=context.getSharedPreferences("standalone",0).getFloat("open_threshold",172f)
   if(!angleListening){angleListening=true;LiveAngles.add(angleListener)}
  }
  updateBufferSize();preferFastRefresh();requestDraw()
  if(!preview){removeCallbacks(clearGuard);postDelayed(clearGuard,100)}
 }
 override fun surfaceChanged(h:SurfaceHolder,format:Int,w:Int,height:Int){
  val changed=w!=outputWidth || height!=outputHeight || format!=outputFormat
  outputWidth=w;outputHeight=height;outputFormat=format
  if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_CHANGED","buffer=${w}x${height}; inner=$inner; changed=$changed; source capture retained",false)
  if(changed){readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1}
  if(!preview){
   GlassFrames.surface(this,surfaceControl)
   if(!preparedStandby && !reflectedCover){if(context.getSharedPreferences("standalone",0).getBoolean("dual",false))GlassFrames.requestFreshCapture() else GlassFrames.outputReady()}
   if(!reflectedCover && context.getSharedPreferences("standalone",0).getBoolean("cover_preview",true) && !context.getSharedPreferences("standalone",0).getBoolean("dual",false))PreviewTransition.markAnimation(surfaceControl)
  }
  preferFastRefresh();requestDraw()
 }
 override fun surfaceDestroyed(h:SurfaceHolder){projectedBlur.clear();outputWidth=0;outputHeight=0;outputFormat=0;MotionGlass.remove(motionListener);if(!preparedStandby && !preview && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event("SURFACE_DESTROYED","inner=$inner",false);removeCallbacks(clearGuard);paintedEffect=false;fallback("");readinessGeneration++;readinessPending=false;lastReadyCapture=-1;lastReadyEndpoint=-1;if(angleListening){LiveAngles.remove(angleListener);angleListening=false};targetAngle=Float.NaN;renderedAngle=Float.NaN;lastFrameNanos=0L;choreographer.removeFrameCallback(vsync);frameQueued=false;appliedRate=0f;if(!preview){PreviewTransition.forgetAnimation(surfaceControl);GlassFrames.surface(this,null)};bitmap=null;frame=null;paint.shader=null;aaNode.discardDisplayList();aaNode.setRenderEffect(null);edgeEffectKey=""}
 /** Reuse the exact shader painter in a normal window View, without attaching this SurfaceView. */
 fun drawEmbedded(canvas:Canvas){drawFrame(canvas)}
 // Opaque B8 composition can paint directly into its window buffer. The
 // transparent screenshot path still needs an isolated layer for CLEAR.
 private var embeddedDrawSucceeded=false
 private val innerBlackPaint=Paint().apply{color=Color.BLACK}
 private val innerFeatherPaint=Paint()
 private var innerFeatherKey=""
 fun releaseEmbedded(){frame=null;bitmap=null;paint.shader=null;program=null;edgeShader=null;aaNode.discardDisplayList();aaNode.setRenderEffect(null);edgeEffectKey=""}
 fun drawComposite(canvas:Canvas,backdrop:GlassFrame,style:FoldFrameStyle,fillCoverHinge:Boolean=false):Boolean{
  if(width<=0||height<=0)return false
  val appPreview=style==FoldFrameStyle.APP_FROST
  val bitmap=backdrop.bitmap
  // The clip, backdrop and shader must describe the same crop for the entire draw.
  val projection=when {
   appPreview -> B8PlaceholderPolicy.layout(bitmap.width,bitmap.height,width,height,true)
   HomeProjectionPolicy.project(homeScene||workspaceScene,backdrop.width,backdrop.height,width,height) ->
    HomeProjectionPolicy.layout(bitmap.width,bitmap.height,width,height)
   else -> null
  }
  val fit=projection?:LiveMirrorLayout.contain(bitmap.width,bitmap.height,width,height)
  canvas.drawColor(Color.BLACK);val saved=canvas.save();canvas.clipRect(fit[1],fit[2],fit[1]+backdrop.bitmap.width*fit[0],fit[2]+backdrop.bitmap.height*fit[0]);embeddedDrawSucceeded=false
  try{
   val visibility=if(standardAnimation&&inner&&style==FoldFrameStyle.STANDARD)InnerPanelFade.visibility(hingeAngle) else 1f
   val region=if(visibility<1f)InnerPanelFade.bounds(width,height,rotation) else null
   // The fully black region is clipped BEFORE backdrop and shader rendering.
   // No texture samples or blur work are submitted for that half of the panel.
   if(region!=null&&visibility==0f)canvas.clipOutRect(region[0],region[1],region[2],region[3])
   drawFrame(canvas,backdrop,fillCoverHinge,projection,appPreview)
   if(region!=null&&visibility>0f){
    innerBlackPaint.alpha=((1f-visibility)*255).toInt()
    canvas.drawRect(region[0],region[1],region[2],region[3],innerBlackPaint)
   }
   if(region!=null){
    val key="$width:$height:$rotation"
    if(key!=innerFeatherKey){
     val g=InnerPanelFade.gradient(width,height,rotation)
     innerFeatherPaint.shader=LinearGradient(g[0],g[1],g[2],g[3],Color.BLACK,Color.TRANSPARENT,Shader.TileMode.CLAMP)
     innerFeatherKey=key
    }
    val feather=InnerPanelFade.featherBounds(width,height,rotation)
    innerFeatherPaint.alpha=((1f-visibility)*255).toInt()
    canvas.drawRect(feather[0],feather[1],feather[2],feather[3],innerFeatherPaint)
   }
   return embeddedDrawSucceeded
  }finally{canvas.restoreToCount(saved)}
 }
 private var b8Suppressed=false
 private fun drawFrame(windowCanvas:Canvas?=null,backdrop:GlassFrame?=null,fillCoverHinge:Boolean=false,projection:FloatArray?=null,appPreview:Boolean=false){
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
   val canvas=windowCanvas ?: holder.lockHardwareCanvas()
   val lockedAt=SystemClock.elapsedRealtimeNanos()
   val windowSave=if(windowCanvas!=null&&backdrop==null)canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null) else -1
   var rendered:GlassFrame?=null
   var endpoint=false
   var bridgeDraw=false
   var applyRegionalBlur=false
   projectedDraw=false
   val rendering=GlassRenderOptions.mode(context)
   val regionalCompositor=(rendering=="system" || rendering=="system_projected") && windowCanvas==null && !preview && !frozen && !reflectedCover && !preparedStandby
   val projectedCompositor=regionalCompositor && rendering=="system_projected"
   if(!regionalCompositor)projectedBlur.clear()
   try{
    systemDraw=false
    val compositor=regionalCompositor && rendering=="system"
    if(backdrop!=null){
     if(projection!=null){
      canvas.drawColor(Color.BLACK)
      drawPlacedBackdrop(canvas,backdrop,projection)
     }else drawScreenshotBackdrop(canvas,backdrop,width,height)
     embeddedDrawSucceeded=true
    } else canvas.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR)
    if(windowCanvas==null)canvas.scale(canvas.width.toFloat()/width,canvas.height.toFloat()/height)
    if(diagnosticMode!=0 && windowCanvas==null && !preview && !frozen && display?.displayId==IncomingAnimationFrame.captureDisplay){
     val captured=frame;val current=Point();display?.getRealSize(current)
     if(captured!=null && captured.displayId==display?.displayId && captured.rotation==rotation && LiveAngles.fresh() && LiveAngles.effectAllowed && GlassFramePolicy.usable(captured.stamp,SystemClock.elapsedRealtime(),captured.width,captured.height,current.x,current.y)){
      val seam=RenderQuality.seam(context.getSharedPreferences("standalone",0).getFloat("seam_offset",.07f))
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
    if(amount<=.003f || (!preview && (!LiveAngles.fresh() || !LiveAngles.effectAllowed || (!inner && targetAngle<=0f)))){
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
    val size=Point()
    if(!preview && !frozen)CoverBridge.size(display,size)
    val live=frame
    val panelId=CoverBridge.identity(display)
    val rejection=when {
     live==null -> "no capture delivered"
     preview || frozen -> ""
     !PanelIdentityPolicy.known(panelId) -> "display identity unavailable or stale"
     live.displayId>=0 && live.displayId!=display?.displayId -> "logical display mismatch"
     live.physicalId!=panelId -> "physical display mismatch: capture=${live.physicalId} target=$panelId"
     live.rotation!=rotation -> "capture rotation mismatch"
     !GlassFramePolicy.usable(live.stamp,SystemClock.elapsedRealtime(),live.width,live.height,size.x,size.y) -> "capture stale or wrong display size"
     else -> ""
    }
    val liveValid=live!=null && rejection.isEmpty()
    if(compositor && !projectedBlur.unavailable){
     applyRegionalBlur=true
     systemDraw=true;fallback("")
     if(liveValid)rendered=live
     // Transparent buffer lets the compositor blur underlying app content.
     // Valid capture remains required by the existing handoff readiness protocol.
     return@runCatching
    }
    val bridge=if(!liveValid && !preview && !frozen && !inner && !reflectedCover && display?.displayId==0 && !context.getSharedPreferences("standalone",0).getBoolean("dual",false))CoverBridge.forDisplay(display) else null
    val f=if(liveValid)live else bridge
    val fresh=liveValid || bridge!=null
    val shader=program
    if(fresh && shader!=null && f!=null){
     fallback("")
     if(bitmap!==f.bitmap){
      bitmap=f.bitmap
      shader.setInputShader("content",BitmapShader(f.bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply{setFilterMode(BitmapShader.FILTER_MODE_LINEAR)})
      var level=f.bitmap
      for(i in 1..7){
       level=f.levels.getOrNull(i-1) ?: Bitmap.createScaledBitmap(level,maxOf(1,level.width/2),maxOf(1,level.height/2),true)
       val map=BitmapShader(level,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP)
       map.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
       map.setLocalMatrix(Matrix().apply{setScale(f.bitmap.width.toFloat()/level.width,f.bitmap.height.toFloat()/level.height)})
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
     val quality=context.getSharedPreferences("standalone",0)
     shader.setFloatUniform("lightBlur",if(rendering=="light")1f else 0f)
     val aaMode=if(quality.getBoolean("antialias_enabled",true))RenderQuality.aaMode(quality.getInt("antialias_method_v2",0)) else 0
     shader.setFloatUniform("aaStrength",if(quality.getBoolean("antialias_enabled",true))RenderQuality.antialias(quality.getFloat("antialias_strength",.35f)) else 0f)
     shader.setFloatUniform("blurStrength",if(rendering=="projection" || rendering=="system" || rendering=="system_projected")0f else RenderQuality.blur(quality.getFloat("blur_strength",RenderQuality.DEFAULT_BLUR))*f.blurRadiusScale)
     shader.setFloatUniform("earlyStretch",quality.getFloat(if(inner)"inner_early_stretch" else "early_stretch",if(inner).9f else 2.7f).let{if(it.isFinite())it.coerceIn(0f,3f) else if(inner).9f else 2.7f})
     shader.setFloatUniform("endStretch",if(quality.getBoolean(if(inner)"inner_enhanced_end_stretch" else "enhanced_end_stretch",true))quality.getFloat(if(inner)"inner_end_stretch" else "end_stretch",if(inner).6f else 1.25f).let{if(it.isFinite())it.coerceIn(if(inner)0f else .8f,1.5f) else if(inner).6f else 1.25f} else .8f)
     val verticalCompression=quality.getFloat(if(inner)"inner_vertical_compression" else "cover_vertical_compression",if(inner).4f else .9f).let{if(it.isFinite())it.coerceIn(0f,2f) else if(inner).4f else .9f}
     shader.setFloatUniform("verticalCompression",verticalCompression)
     // Liquid Glass is an on/off switch now: any saved value above 0 means on (full effect).
     shader.setFloatUniform("liquid",if(RenderQuality.liquid(quality.getFloat("liquid_glass",RenderQuality.DEFAULT_LIQUID))>0f)1f else 0f)
     shader.setFloatUniform("lgBevel",quality.getFloat("lg_bevel",1f).let{if(it.isFinite())it.coerceIn(.5f,2f) else 1f})
     shader.setFloatUniform("lgStrength",quality.getFloat("lg_strength",1f).let{if(it.isFinite())it.coerceIn(0f,2f) else 1f})
     shader.setFloatUniform("lgCorner",quality.getFloat("lg_corner",0f).let{if(it.isFinite())it.coerceIn(0f,1f) else 0f})
     shader.setFloatUniform("startupEasing",if(quality.getBoolean(if(inner)"inner_startup_easing" else "startup_easing",true))1f else 0f)
     shader.setFloatUniform("windowReveal",if(quality.getBoolean("window_reveal_v2",true))1f else 0f)
     shader.setFloatUniform("fillCoverHinge",if(fillCoverHinge)1f else 0f)
     shader.setFloatUniform("appPreview",if(appPreview)1f else 0f)
     shader.setFloatUniform("reflectedCover",if(reflectedCover)1f else 0f)
     shader.setFloatUniform("seamOffset",RenderQuality.seam(quality.getFloat("seam_offset",.07f)))
     shader.setFloatUniform("opaqueContent",if(opaqueContent)1f else 0f)
     shader.setFloatUniform("texSize",f.bitmap.width.toFloat(),f.bitmap.height.toFloat())
     shader.setFloatUniform("origin",if(fallback)width-ew else 0f,if(fallback)(height-eh)/2f else 0f)
     shader.setFloatUniform("sampleScale",if(projected)width/ew else 1f,if(projected)height/eh else 1f)
     if(ScreenshotMotionPolicy.usesMotion(standardAnimation,backdrop!=null,preview,frozen))MotionGlass.offset(rotation,motionOffset,inner || reflectedCover) else {motionOffset[0]=0f;motionOffset[1]=0f}
     shader.setFloatUniform("motionOffset",motionOffset[0],motionOffset[1])
     shader.setFloatUniform("sampleOffset",if(fit!=null)-fit[1]/ew else 0f,if(fit!=null)-fit[2]/eh else 0f)
     shader.setFloatUniform("extent",if(projected)width.toFloat() else ew,if(projected)height.toFloat() else eh);shader.setFloatUniform("progress",amount.coerceIn(0f,1f));shader.setFloatUniform("intensity",if(regionalCompositor)0f else intensity)
     // Inner progress already includes the user's fully-open threshold (default 172°).
     val radians=if(inner) amount.coerceIn(0f,1f)*(Math.PI.toFloat()/2f) else
      Math.PI.toFloat()-(if(hingeAngle.isFinite())hingeAngle.coerceIn(0f,180f) else amount*110f)*(Math.PI.toFloat()/180f)
     shader.setFloatUniform("foldRadians",radians)
     shader.setFloatUniform("inner",if(inner)1f else 0f);shader.setFloatUniform("fallback",if(fallback)1f else 0f)
     shader.setFloatUniform("horizontal",if(rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_270)1f else 0f)
     shader.setFloatUniform("reverse",if(rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_180)1f else 0f)
     paint.shader=shader;drawGlass(canvas,if(appPreview)0 else aaMode,RenderQuality.antialias(quality.getFloat("antialias_strength",.35f)))
     if(regionalCompositor)applyRegionalBlur=true
     if(bridge!=null){
      bridgeDraw=true
      HandoffStartupTrace.event("BRIDGE_DRAW","outgoing=${bridge.physicalId}; cover view=${width}x${height}; temporary projected glass")
     }
     if(bridge==null && !preview && !frozen && f.width==size.x && f.height==size.y && (inner || (width==size.x && height==size.y)))rendered=f
    }else{
     fallback(if(shader==null)"shader unavailable" else rejection.ifEmpty{"capture stale or wrong display size"})
     // Honest, live black-fade fallback; never leave stale captured content visible.
     val horizontal=rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_270
     val reversed=rotation==Surface.ROTATION_90||rotation==Surface.ROTATION_180
     val colors=IntArray(65){i->var x=i/64f;if(reversed)x=1f-x;val edge=if(inner)1f-2*x else x;Color.argb((255*DuoShadeCurve.alpha(amount,edge,intensity)).toInt(),0,0,0)}
     paint.shader=LinearGradient(0f,0f,if(horizontal)0f else width.toFloat(),if(horizontal)height.toFloat() else 0f,colors,null,Shader.TileMode.CLAMP)
     canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)
    }
   }finally{
    // Synchronize the owned blur child with the projected buffer, including clear/fallback frames.
    if(regionalCompositor){
     val quality=context.getSharedPreferences("standalone",0)
     val progress=if(inner)amount else if(hingeAngle.isFinite())hingeAngle/90f else amount*110f/90f
     val regions=if(applyRegionalBlur)CompositorBlurRegions.build(canvas.width,canvas.height,inner,rotation,progress,quality.getFloat("notification_blur_radius",250f)*canvas.width/width.toFloat(),intensity) else emptyArray<FloatArray>()
     if(quality.getBoolean("notification_blur_solid_mask",false))regions.forEach{it[1]=1f}
     val accepted=projectedBlur.apply(surfaceControl,canvas.width,canvas.height,display,regions){applyTransactionToFrame(it)}
     projectedDraw=projectedCompositor && accepted && applyRegionalBlur
     if(systemDraw && !accepted){systemDraw=false;rendered=null}
    }
    // Successful rendering (including system blur with validated capture) or endpoint clear qualifies.
    // Attach before posting this buffer. A fallback draw never sends readiness.
    if(windowCanvas==null){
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
      if(!bridgeDraw)startupFrame(rendered,endpoint,traceId);if(rendered!=null || endpoint)trackReadyFrame(rendered,endpoint)}finally{
      val posting=SystemClock.elapsedRealtimeNanos()
      holder.unlockCanvasAndPost(canvas)
      if(revealPreparedDraw && !preparedStandby){revealPreparedDraw=false;alpha=1f;HandoffStartupTrace.event("PREPARED_RENDERER_POST","inner=$inner; view=${width}x${height}; first active buffer posted; not commit proof",false)}
      if(!preparedStandby && !preview && !frozen && !reflectedCover && display?.displayId==0)HandoffStartupTrace.event(if(bridgeDraw)"BRIDGE_POST" else if(rendered!=null && HandoffStartupTrace.matches(traceId,rendered))"GLASS_POST" else "NON_GLASS_POST","lockMs=${(lockedAt-started)/1000000}; drawAndReadinessMs=${(posting-lockedAt)/1000000}; postMs=${(SystemClock.elapsedRealtimeNanos()-posting)/1000000}",id=traceId)
     }
    }else if(windowSave>=0)canvas.restoreToCount(windowSave)
    // Embedded Duo paints are not surface submissions, and secondary/reflected
    // painters must not be pooled with the primary surface's frame rate.
    if(windowCanvas==null && !preparedStandby && !preview && !frozen && !reflectedCover && amount>.0001f){
     val submittedAt=SystemClock.elapsedRealtimeNanos()
     val telemetryPrefs=context.getSharedPreferences("standalone",0)
     if(!telemetryPrefs.getBoolean("dual",false) &&
        !(telemetryPrefs.getBoolean("b8_snapshot_test",false)&&telemetryPrefs.getBoolean("live_b8_enabled",false)))
      FrameTelemetry.record(inner,this,submittedAt,submittedAt-started,appliedRate)
    }
   }
   embeddedDrawSucceeded=true
  }.onFailure{embeddedDrawSucceeded=false;readinessGeneration++;readinessPending=false;RecoveryLog.add("Glass draw error: ${it.javaClass.simpleName}: ${it.message}")}
 }
}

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
 private var stamp=0L
 private var loggedStamp=0L
 private var loggedAt=0L
 private val freshness=object:Runnable{override fun run(){invalidate();postDelayed(this,100)}}
 init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS}
 fun configure(frame:GlassFrame,amount:Float,intensity:Float,inner:Boolean,rotation:Int,angle:Float){
  this.frame=frame;stamp=frame.stamp
  if(HandoffVisualPolicy.ANIMATION_ENABLED)painter.configure(frame,amount,intensity,inner,rotation,true,angle,true)
  postInvalidateOnAnimation()
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);painter.layout(0,0,w,h)}
 override fun onDraw(canvas:Canvas){
  super.onDraw(canvas)
  frame?.let{drawScreenshotBackdrop(canvas,it,width,height)}
  if(HandoffVisualPolicy.ANIMATION_ENABLED)painter.drawEmbedded(canvas)
  if(stamp!=loggedStamp && (loggedAt==0L || SystemClock.elapsedRealtime()-loggedAt>=1000L)){loggedStamp=stamp;loggedAt=SystemClock.elapsedRealtime();RecoveryLog.add("Screenshot composite drawn; plain coverage=${!HandoffVisualPolicy.ANIMATION_ENABLED}; D${display?.displayId}; size=${width}x$height; capture=$stamp; hardware=${canvas.isHardwareAccelerated}")}
 }
 override fun onAttachedToWindow(){super.onAttachedToWindow();post(freshness)}
 override fun onDetachedFromWindow(){removeCallbacks(freshness);super.onDetachedFromWindow()}
}
