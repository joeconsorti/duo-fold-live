package org.duofold.live;

import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.*;
import static org.duofold.live.LiveV2OutgoingDrawTest.*;

/** Real producer, ownership gate and window; supply the two layouts and compositor latch separately. */
public class LiveV2DepartingHostTest {
    private static int checks;
    private static void check(boolean value,String name) {
        checks++;
        if (!value) throw new AssertionError(name);
    }
    private static void compositor() {
        Runnable work;
        while ((work=SurfaceControl.commits.poll())!=null) work.run();
        while ((work=Handler.ui.poll())!=null) work.run();
    }
    private static void vsync() { Choreographer.getInstance().tick(SystemClock.nanos); }
    private static void replay(boolean closing,boolean landscape,int interruption) {
        LiveV2Outgoing outgoing=LiveV2Outgoing.INSTANCE;
        outgoing.clear();
        PanelIdentity.accept(null);
        long leg=SystemClock.now+5000;
        at(leg*1_000_000);
        StandaloneService service=new StandaloneService();
        service.stroke=leg;
        service.normalWindowReady=false;
        LiveAngles.angle=closing?164:9;
        Display primary=display(closing,landscape,0),secondary=display(!closing,landscape,1);
        secondary.state=secondary.committed=1;
        int peerWidth=secondary.width,peerHeight=secondary.height;
        Bundle reply=new Bundle();
        reply.putBundle("panelIdentity",mapping(primary,secondary));
        reply.putLong("outgoingSession",leg);
        reply.putLong("liveV2Session",leg);
        reply.putLong("outgoingCaptureAt",leg);
        reply.putLong("outgoingUntil",leg+7000);
        reply.putLong("startupUntil",leg+800);
        reply.putString("outgoingPhysical",primary.physical);
        reply.putInt("liveV2OriginSlot",closing?1:0);
        for (String flag:new String[]{"liveV2EarlyHandoff","liveV2AnimateOutgoing","clientInteractive","clientAnimation"}) reply.putBoolean(flag,true);
        reply.putBoolean("liveV2FollowNative",interruption==0);
        outgoing.update(service,reply);
        var window=new LiveV2OutgoingWindow(service,secondary,leg);
        window.show();
        at((leg+20)*1_000_000);
        var own=new GlassFrame(primary.physical,primary.width,primary.height,primary.rotation,leg+1);
        GlassFrames.deliver(own);
        outgoing.primaryFramePosted(own,primary,closing,LiveAngles.angle);
        outgoing.sourceCommitted(leg,own,primary,closing);
        check(outgoing.getAnimatedSourceReadyAt()==leg && outgoing.getExchangeReadyAt()==0,
            "an old-primary commit alone cannot start the swap");
        window.refresh();
        check(service.windows.requested.width==primary.width && service.windows.requested.height==primary.height,
            "the secure window requests departing native bounds before the OS remap");
        check(service.windows.view.width==secondary.width,"WM may continue using the other panel's bounds");
        var producer=new LiveV2DepartingHost(service,leg,own);
        producer.start();
        var host=SurfaceControlViewHost.last;
        var surface=(SurfaceView)host.view;
        check(surface.secure && host.clockDisplay.getDisplayId()==0,"native producer uses a secure surface and the lit display clock");
        check(surface.touchThrough,"prepared display content cannot receive the user's touches");
        check(host.pkg.layer==service.attached && host.pkg.layer.alpha==0f,"producer is attached hidden");
        check(surface.holder.width==primary.width && surface.holder.height==primary.height,"buffer is native before D1 relayout");
        surface.holder.create();
        check(outgoing.getExchangeReadyAt()==0,"surface creation cannot authorize an exchange");
        if (interruption==1) surface.holder.rejectPost=true;
        vsync();
        if (interruption==1) {
            check(outgoing.getExchangeReadyAt()==0 && host.released && host.pkg.released,"failed post retires producer without a readiness ticket");
        } else {
            check(surface.holder.last.drawn==own.getBitmap() && outgoing.getExchangeReadyAt()==leg,
                "only a successfully queued, textured replacement can join the source commit");
            check(host.pkg.layer.alpha==0f && !SurfaceControl.commits.isEmpty(),
                "an asleep peer may delay the latch; prepared pixels are invisible on this mapping");
            if (interruption==2) {
                producer.close(); compositor();
                check(outgoing.getExchangeReadyAt()==0 && host.pkg.layer.alpha==0f,"late buffer callback cannot resurrect a canceled stroke");
            } else {
                // Alpha.41 software samples. The departing screen remaps correctly while
                // the arriving D0 still reports the departing width/height and is OFF.
                at((leg+(closing?146:134))*1_000_000);
                primary=display(!closing,landscape,0);
                secondary=display(closing,landscape,1);
                primary.width=secondary.width;primary.height=secondary.height;
                primary.state=primary.committed=secondary.state=secondary.committed=1;
                int sourceWidth=secondary.width,sourceHeight=secondary.height;
                secondary.width=peerWidth;secondary.height=peerHeight;
                mapping(primary,secondary);producer.refresh();
                check(host.pkg.layer.alpha==1f,"the fixed source buffer can resume on its verified D1 ID with the peer's old layout still reported");
                secondary.width=sourceWidth;secondary.height=sourceHeight;
                mapping(primary,secondary);producer.refresh();
                check(host.pkg.layer.alpha==1f,"arm on the verified source-to-D1 map while both panels report OFF");
                at((leg+(closing?185:162))*1_000_000);
                primary.state=primary.committed=secondary.state=secondary.committed=2;
                mapping(primary,secondary);compositor();producer.refresh();vsync();
                check(surface.holder.posts==2 && host.pkg.layer.alpha==1f && service.windows.view.width!=secondary.width,
                    "animate on the first independent vsync while the normal window still has peer bounds");
                int nativeWidth=secondary.width;secondary.width++;mapping(primary,secondary);producer.refresh();
                check(host.pkg.layer.alpha==0f,"withdraw on wrong departing geometry");
                secondary.width=nativeWidth;mapping(primary,secondary);producer.refresh();
                check(host.pkg.layer.alpha==1f,"restore own native mapping");
                surface.holder.create();
                check(outgoing.getExchangeReadyAt()==leg && host.pkg.layer.alpha==1f,
                    "a repeated same-size configuration callback keeps the current visible buffer");
                service.normalWindowReady=true;producer.refresh();
                check(host.pkg.layer.alpha==0f,"hand over to a committed normal animation");
                service.normalWindowReady=false;producer.refresh();
                check(host.pkg.layer.alpha==1f,"resume if the normal window loses its frame");
                surface.holder.destroy();
                check(outgoing.getExchangeReadyAt()==0 && host.pkg.layer.alpha==0f,"surface loss withdraws the old buffer");
                surface.holder.create();vsync();compositor();
                check(outgoing.getExchangeReadyAt()==leg,"recreated surface needs its own posted frame");
                service.keyguard.locked=true;producer.refresh();compositor();
                check(host.released && host.pkg.released && host.pkg.layer.alpha==0f && outgoing.getExchangeReadyAt()==0,
                    "lock releases all content and stale callbacks cannot expose it");
            }
        }
        producer.close();window.close();outgoing.clear();compositor();
    }
    private static void incoming(boolean closing, boolean landscape) {
        LiveV2Outgoing owner=LiveV2Outgoing.INSTANCE;
        owner.clear();
        PanelIdentity.accept(null);
        long leg=SystemClock.now+5000,shutter=leg+7;
        at(shutter*1_000_000);
        StandaloneService service=new StandaloneService();
        service.stroke=leg;
        LiveAngles.angle=closing?167:4;
        Display source=display(closing,landscape,0),peer=display(!closing,landscape,1);
        peer.state=peer.committed=1;
        Bundle reply=new Bundle();
        reply.putBundle("panelIdentity",mapping(source,peer));
        reply.putLong("outgoingSession",leg);
        reply.putLong("liveV2Session",leg);
        reply.putLong("liveV2LegStart",leg);
        reply.putLong("outgoingCaptureAt",shutter);
        reply.putLong("outgoingUntil",leg+7000);
        reply.putLong("startupUntil",leg+800);
        reply.putString("outgoingPhysical",source.physical);
        reply.putInt("liveV2OriginSlot",closing?1:0);
        for(String flag:new String[]{"liveV2EarlyHandoff","liveV2FollowNative","liveV2AnimateOutgoing","clientInteractive","clientAnimation"})
            reply.putBoolean(flag,true);
        owner.update(service,reply);
        check(owner.transferFrame()==null,"peer cannot use ordinary or previous-stroke captures");
        at((shutter+18)*1_000_000);
        GlassFrame image=new GlassFrame(source.physical,source.width,source.height,source.rotation,shutter+1);
        GlassFrames.deliver(image);
        check(owner.transferFrame()==image,"fresh selected source is eligible for the explicit transfer preview");
        Bundle target=PanelIdentity.transitionPanel(source.physical,shutter,true);
        check(target!=null&&target.getInt("display")==1,"resolve the sleeping physical destination");
        var producer=new LiveV2DepartingHost(service,shutter,image,target);
        producer.start();
        var host=SurfaceControlViewHost.last;
        var surface=(SurfaceView)host.view;
        var d0=service.displayParents[0];
        var d1=service.displayParents[1];
        check(service.attachCalls==2 && d0!=null && d1!=null && d0!=d1 && host.pkg.layer.parent==d1,
              "both empty parents are installed and the secure producer begins on the verified peer");
        check(surface.holder.width==peer.width&&surface.holder.height==peer.height&&surface.secure&&surface.touchThrough,
              "peer producer has native dimensions, secure content and no input");
        check(GlassFrames.exclusions.contains(producer),"exclude the whole preview from native glass captures before first show");
        surface.holder.create();
        check(owner.getPeerFrameReadyAt()==0,"surface readiness alone cannot wake the peer");
        vsync();
        check(owner.getPeerFrameReadyAt()==shutter&&host.pkg.layer.alpha==1f&&surface.holder.last.drawn==image.getBitmap(),
              "stage visible textured buffer on the peer before its first ON");
        check(owner.getPeerFrameCommittedAt()==0 && !producer.coversAppHandoff(leg),
              "a queued preview cannot start the swap or withdraw the app wallpaper");
        var firstCommit=SurfaceControl.commits.poll();
        check(firstCommit!=null && !SurfaceControl.commits.isEmpty(),"the buffer and its visible placement commit independently");
        if(landscape) {
            var placement=SurfaceControl.commits.remove();
            SurfaceControl.commits.add(firstCommit);
            firstCommit=placement;
        }
        firstCommit.run();
        while(!Handler.ui.isEmpty()) Handler.ui.remove().run();
        check(owner.getPeerFrameCommittedAt()==0 && !producer.coversAppHandoff(leg),
              "one commit alone cannot start the swap or withdraw the app wallpaper");
        compositor();
        check(owner.getPeerFrameCommittedAt()==shutter && producer.coversAppHandoff(leg) && !producer.coversAppHandoff(leg-1),
              "both current commits authorize the preview and only its own fold");
        if(landscape) {
            surface.holder.destroy();surface.holder.create();vsync();
            check(owner.getPeerFrameCommittedAt()==0 && !producer.coversAppHandoff(leg),
                  "recreating the preview temporarily restores the photo and requires fresh commits");
            compositor();
            check(owner.getPeerFrameCommittedAt()==shutter && producer.coversAppHandoff(leg),
                  "a replacement surface can recover on the same fold");
        }
        int queuedPosts=surface.holder.posts;
        Display arriving=display(!closing,landscape,0),departing=display(closing,landscape,1);
        int w=arriving.width,h=arriving.height;
        arriving.width=source.width;arriving.height=source.height;
        arriving.state=arriving.committed=departing.state=departing.committed=1;
        // Replay the slow alpha.43 handoff after the startup-image budget.
        // Duplicate IDs arrive first while both logical displays still exist.
        at((leg+1870)*1_000_000);
        Bundle ambiguous=mapping(arriving,departing);
        ambiguous.getBundle("d0").putString("id",departing.physical);
        producer.refresh();
        check(host.pkg.layer.alpha==0f&&owner.getPeerFrameReadyAt()==0,"ambiguous display pair hides the buffer and revokes peer readiness");
        check(owner.getPeerFrameCommittedAt()==0 && producer.coversAppHandoff(leg),
              "an ambiguous map revokes transfer readiness while preserving an established app-background hold");
        at((leg+1900)*1_000_000);
        Bundle observed=mapping(arriving,departing);
        observed.putLong("mappingLeg",leg);observed.putLong("mappingUntil",leg+3900);
        check(PanelIdentity.currentMappingSample(observed,leg,SystemClock.now)&&
              !PanelIdentity.currentStartupSample(observed,leg,SystemClock.now),
              "a fresh display callback during a slow fold authorizes only the current mapping");
        check(!PanelIdentity.currentMappingSample(observed,leg-1,SystemClock.now)&&
              !PanelIdentity.currentMappingSample(observed,leg,SystemClock.now+65),
              "late or cross-leg display callbacks cannot reveal a buffer");
        observed.putLong("mappingUntil",SystemClock.now);
        check(!PanelIdentity.currentMappingSample(observed,leg,SystemClock.now),"endpoint deadline expires a fresh display read");
        observed.putLong("mappingUntil",leg+3900);
        producer.refresh();
        check(service.attachCalls==2 && host.pkg.layer.parent==d0 && host.pkg.layer.visible && host.pkg.layer.alpha==1f &&
              surface.holder.width==w && surface.holder.height==h && surface.holder.posts==queuedPosts,
              "the same posted buffer transfers to the prepared D0 parent with no new WM attachment or render");
        arriving.width=w;arriving.height=h;
        arriving.state=arriving.committed=departing.state=departing.committed=2;
        mapping(arriving,departing);producer.refresh();
        reply.putLong("liveV2NativeFrameReady",leg-1);
        owner.update(service,reply);producer.refresh();
        check(host.pkg.layer.alpha==1f,"previous native frame acknowledgement cannot uncover the current preview");
        if(!landscape){
            reply.putLong("liveV2NativeFrameReady",leg);
            owner.update(service,reply);producer.refresh();
            check(host.pkg.layer.alpha==0f,"retire only after current native glass and foreground window readiness");
        }else{
            owner.clear();service.stroke=0;service.returnStroke=leg;service.returnLeg=leg;
            service.returnInner=!closing;service.deadline=SystemClock.now+1000;
            producer.refresh();
            check(host.pkg.layer.alpha==1f && producer.coversAppHandoff(leg),
                  "endpoint can precede destination glass and retain preview and wallpaper ownership");
            service.keyguard.locked=true;
            producer.refresh();
            check(host.released&&host.pkg.layer.alpha==0f && !producer.coversAppHandoff(leg),"lock revokes an endpoint preview immediately");
        }
        producer.close();
        check(host.released&&!GlassFrames.exclusions.contains(producer),"close releases the preview and exclusion");
        check(d0.released && d1.released && host.pkg.layer.parent==null && !producer.coversAppHandoff(leg),
              "closing releases both display parents and cannot keep the wallpaper hidden");
        owner.clear();PanelIdentity.accept(null);compositor();
    }
    public static void main(String[] args) {
        for(boolean closing:new boolean[]{false,true})for(boolean landscape:new boolean[]{false,true})incoming(closing,landscape);
        for (boolean closing:new boolean[]{false,true})
            for (boolean landscape:new boolean[]{false,true})
                for (int interruption=0;interruption<3;interruption++) replay(closing,landscape,interruption);
        System.out.println("LiveV2DepartingHostTest: "+checks+" native-buffer, power/remap ordering, rollback and cleanup checks passed (simulated displays)");
    }
}
