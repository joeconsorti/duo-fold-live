package org.duofold.live;

import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;

/** Real compiled window callbacks, with independently scheduled angle and display clocks. */
public class LiveV2OutgoingDrawTest {
    private static final String COVER="local:4630947123231501204", INNER="local:4630947004648141459";
    private static int checks;
    private static void check(boolean value,String message) {
        checks++;
        if(!value)throw new AssertionError(message);
    }
    static void at(long nanos) {
        SystemClock.nanos=nanos;
        SystemClock.now=nanos/1_000_000;
    }
    private static boolean progresses(float from,float next,float target) {
        return from<target ? next>from && next<=target : next<from && next>=target;
    }
    static Display display(boolean inner,boolean landscape,int id) {
        Display d=new Display();
        d.id=id; d.physical=inner?INNER:COVER;
        d.width=inner?2448:1248; d.height=inner?1848:1972;
        if(landscape) { int w=d.width; d.width=d.height; d.height=w; d.rotation=1; }
        return d;
    }
    private static Bundle row(Display display) {
        Bundle b=new Bundle();
        b.putString("id",display.physical);
        b.putInt("w",display.width); b.putInt("h",display.height); b.putInt("r",display.rotation);
        b.putInt("state",display.state); b.putInt("committed",display.committed);
        return b;
    }
    static Bundle mapping(Display primary,Display secondary) {
        Bundle b=new Bundle();
        b.putString("nativeCover",COVER); b.putString("nativeInner",INNER);
        b.putLong("stamp",SystemClock.now);
        b.putBundle("d0",row(primary)); b.putBundle("d1",row(secondary));
        PanelIdentity.accept(b);
        return b;
    }
    private static void stroke(boolean closing,boolean landscape) {
        LiveV2Outgoing owner=LiveV2Outgoing.INSTANCE;
        owner.clear(); PanelIdentity.accept(null);
        StandaloneService context=new StandaloneService();
        long session=SystemClock.now+5000;
        at(session*1_000_000);
        FrameTelemetry.liveSession(session);
        Display source=display(closing,landscape,0), peer=display(!closing,landscape,1);
        peer.state=peer.committed=1;
        Bundle reply=new Bundle();
        reply.putBundle("panelIdentity",mapping(source,peer));
        reply.putLong("outgoingSession",session); reply.putLong("liveV2Session",session);
        reply.putLong("outgoingCaptureAt",session); reply.putLong("outgoingUntil",session+3500);
        reply.putLong("startupUntil",session+800);
        reply.putString("outgoingPhysical",source.physical);
        reply.putInt("liveV2OriginSlot",closing?1:0);
        reply.putBoolean("liveV2EarlyHandoff",true);
        reply.putBoolean("liveV2AnimateOutgoing",true);
        reply.putBoolean("clientInteractive",true); reply.putBoolean("clientAnimation",true);
        owner.update(context,reply);
        LiveV2OutgoingWindow window=new LiveV2OutgoingWindow(context,peer,session);
        window.show();
        View view=context.windows.view;
        check(view.vsync()!=null && !view.nextFrame,"an OFF peer does no animation work");
        FoldDiagnostics.events.clear();
        check(!window.redrawMapped(),"the opposite sleeping panel cannot consume the outgoing redraw");
        GlassFrame captured=new GlassFrame(source.physical,source.width,source.height,source.rotation,session+1);
        GlassFrame raw=new GlassFrame(source.physical,source.width,source.height,source.rotation,session+1,true);
        at((session+20)*1_000_000);
        float primaryPose=closing?166:4;
        owner.primaryFramePosted(raw,source,closing,primaryPose);
        at((session+30)*1_000_000);
        source=display(!closing,landscape,0);
        Display outgoing=display(closing,landscape,1);
        peer.physical=outgoing.physical; peer.width=outgoing.width; peer.height=outgoing.height;
        peer.rotation=outgoing.rotation; peer.state=peer.committed=2;
        int nativeWidth=source.width,nativeHeight=source.height;
        source.width=peer.width;source.height=peer.height;
        mapping(source,peer);
        int layouts=view.layoutRequests;
        check(window.redrawMapped() && view.dirty && view.layoutRequests==layouts+1,
                "request the departing panel layout while the destination still has stale dimensions");
        view.layout(0,0,peer.width,peer.height);
        check(window.redrawMapped() && view.layoutRequests==layouts+1,"native view needs only an invalidation");
        LiveAngles.angle=closing?160:8;
        FrostSurface.shades.clear();
        Canvas waiting=view.vsync();
        check(waiting!=null && waiting.drawn==null && view.nextFrame && FrostSurface.shades.size()==1,
                "the lit panel animates its shade while awaiting its own pixels");
        float shadePose=FrostSurface.shades.get(0);
        check(progresses(primaryPose,shadePose,LiveAngles.angle) && shadePose!=LiveAngles.angle,
                "the outgoing view continues from the rendered primary pose");
        at((session+35)*1_000_000);
        GlassFrames.acquired.invoke(raw);
        FrostSurface.draws=0;
        Canvas first=view.vsync();
        check(first!=null && first.drawn==raw.getBitmap() && FrostSurface.draws==1,
                "the raw native frame must animate while blur levels are pending");
        view.getViewTreeObserver().commit();
        check(FoldDiagnostics.events.stream().anyMatch(e->e.contains("V2 OUTGOING_D1_COMMIT leg="+session+" physical="+peer.physical)),
                "callback for this departing screen can be recorded before D0 has native size");
        source.width=nativeWidth;source.height=nativeHeight;
        mapping(source,peer);
        float rawPose=FrostSurface.poses.get(FrostSurface.poses.size()-1);
        check(progresses(shadePose,rawPose,LiveAngles.angle),"the shutter never rewinds the projected pose");
        check(FrameTelemetry.INSTANCE.report(SystemClock.nanos).contains("1 draws, unmeasured draws/s, max gap unmeasured, first +35 ms"),
                "first projected outgoing draw precedes worker completion");
        at((session+40)*1_000_000);
        GlassFrames.deliver(captured);
        FrostSurface.draws=0; FrostSurface.poses.clear();
        int sensorUpdates=0;
        for(int i=0;i<120;i++) {
            at((session+50)*1_000_000+i*8_333_334L);
            if(i%4==0) {
                sensorUpdates++;
                LiveAngles.angle=closing?160-i*.8f:8+i*.8f;
                mapping(source,peer);
            }
            Canvas canvas=view.vsync();
            check(canvas!=null && canvas.drawn==captured.getBitmap(),"each display frame retains this panel's image");
            view.getViewTreeObserver().commit();
        }
        check(sensorUpdates==30 && FrostSurface.draws==120,"120 display callbacks draw independently of 30 hinge samples");
        check(progresses(rawPose,FrostSurface.poses.get(0),closing?160:8),
                "refining the image preserves the current direction and smoothing");
        check(FrostSurface.poses.stream().distinct().count()>100,"intermediate frames advance the existing smoothing");
        String report=FrameTelemetry.INSTANCE.report(SystemClock.nanos);
        check(report.contains("121 draws, 119.2 draws/s"),"outgoing draw telemetry includes the first raw frame and the measured cadence");
        // Delay a UI traversal without inventing submissions for its missed display frames.
        at(SystemClock.nanos+120_000_000);
        mapping(source,peer);
        check(view.vsync()!=null,"next real traversal resumes after a stall");
        check(FrameTelemetry.INSTANCE.report(SystemClock.nanos).contains("max gap 120 ms"),"real callback gaps stay measurable");
        FrostSurface.failDraw=true;
        int shadeCount=FrostSurface.shades.size();
        at(SystemClock.nanos+8_333_334);
        Canvas fallback=view.vsync();
        check(fallback!=null && fallback.drawn==null && FrostSurface.shades.size()==shadeCount+1 && !window.getHasFrame(),
                "an unavailable shader draws the moving shade and never exposes the flat screenshot");
        FrostSurface.failDraw=false;
        at(SystemClock.nanos+8_333_334);
        check(view.vsync().drawn==captured.getBitmap(),"textured motion recovers on the next usable frame");
        for(boolean rotated:new boolean[]{true,false}) {
            int oldWidth=peer.width;
            peer.width=peer.height; peer.height=oldWidth;
            peer.rotation=rotated ? (landscape?0:1) : (landscape?1:0);
            view.layout(0,0,peer.width,peer.height);
            at(SystemClock.nanos+8_333_334);
            mapping(source,peer);
            shadeCount=FrostSurface.shades.size();
            Canvas resized=view.vsync();
            if(rotated)check(resized.drawn==null && FrostSurface.shades.size()==shadeCount+1 && view.nextFrame,
                    "after rotation, use the moving shade until a matching image can draw");
            else check(resized.drawn==captured.getBitmap(),"restoring exact geometry recovers the textured projection");
        }
        for(int interruption=0;interruption<6;interruption++) {
            if(interruption==0)context.keyguard.locked=true;
            if(interruption==1)context.power.interactive=false;
            if(interruption==2)RuntimeSettings.enabled=false;
            if(interruption==3)FoldingModeSettings.v2=false;
            if(interruption==4)RuntimeConsent.consent=false;
            if(interruption==5)LiveAngles.isFresh=false;
            at(SystemClock.nanos+8_333_334);
            mapping(source,peer);
            view.vsync();
            check(!view.nextFrame,"interrupted or stale animation stops its frame loop");
            if(interruption<5)check(!window.getHasFrame(),"withdraw outgoing content after authorization changes");
            context.keyguard.locked=false; context.power.interactive=true;
            RuntimeSettings.enabled=FoldingModeSettings.v2=RuntimeConsent.consent=LiveAngles.isFresh=true;
            window.refresh();
            view.vsync();
            check(view.nextFrame,"an eligible refresh can restart frame pacing");
        }
        at((session+3500)*1_000_000);
        view.vsync();
        check(!view.nextFrame && !window.getHasFrame(),"lease expiry stops drawing without a sensor message");
        window.close();
        check(!view.attached && view.vsync()==null,"detached window cannot redraw or retain its last image");
        owner.clear();
        view.getViewTreeObserver().commit();
        FrameTelemetry.liveSession(0);
    }
    public static void main(String[] args) {
        for(boolean closing:new boolean[]{false,true})
            for(boolean landscape:new boolean[]{false,true})stroke(closing,landscape);
        System.out.println("LiveV2OutgoingDrawTest: "+checks+" compiled window frame pacing, smoothing, remap and cleanup checks passed");
    }
}
