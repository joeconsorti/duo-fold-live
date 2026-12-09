package org.duofold.live;

import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;

/** Feed alpha.22's primary exchange into the production mapping gate. */
public class LiveV2PanelMappingTest {
    private static final String INNER="local:4630947004648141459", COVER="local:4630947123231501204";
    private static int checks;

    private static void expect(Bundle panels,long now,String wanted){
        checks++;
        if(!wanted.equals(PanelIdentity.readyNativePrimary(panels,now)))
            throw new AssertionError("unexpected destination at "+now+"; expected '"+wanted+"'");
    }

    private static void remap(long stamp,boolean toInner){
        String target=toInner?INNER:COVER;
        Bundle panels=new Bundle(),row=new Bundle();
        panels.putBundle("d0",row);
        panels.putString("nativeInner",INNER);
        panels.putString("nativeCover",COVER);
        panels.putLong("stamp",stamp);
        row.putString("id",target);
        row.putInt("w",toInner?1248:2448);row.putInt("h",toInner?1972:1848);
        row.putInt("state",1);row.putInt("committed",1);
        expect(panels,stamp,"");
        row.putInt("state",2);expect(panels,stamp,"");
        row.putInt("committed",2);expect(panels,stamp,"");
        row.putInt("w",toInner?2448:1248);row.putInt("h",toInner?1848:1972);
        expect(panels,stamp,target);
        expect(panels,stamp+251,"");
        expect(panels,stamp-1,"");
        row.putInt("state",1);expect(panels,stamp,"");
        row.putInt("state",2);row.putString("id","unknown");expect(panels,stamp,"");
        row.putString("id",target);panels.putString(toInner?"nativeInner":"nativeCover","");
        expect(panels,stamp,"");
    }

    private static void check(boolean value, String message){
        checks++;
        if(!value)throw new AssertionError(message);
    }

    private static void startup(boolean fromInner, boolean landscape){
        long session=39153866, now=session+256;
        String source=fromInner?INNER:COVER, destination=fromInner?COVER:INNER;
        int w=fromInner?2448:1248, h=fromInner?1848:1972;
        if(landscape){int temp=w;w=h;h=temp;}
        final int width=w,height=h,rotation=landscape?1:0;
        Bundle sample=new Bundle(), primary=new Bundle(), secondary=new Bundle();
        sample.putLong("startupSession",session);sample.putLong("startupUntil",session+800);
        sample.putString("nativeInner",INNER);sample.putString("nativeCover",COVER);
        sample.putLong("stamp",now);sample.putBundle("d0",primary);sample.putBundle("d1",secondary);
        primary.putString("id",destination);secondary.putString("id",source);
        secondary.putInt("w",width);secondary.putInt("h",height);secondary.putInt("r",rotation);
        secondary.putInt("state",2);secondary.putInt("committed",2);
        Display display=new Display();
        display.id=1;display.width=width;display.height=height;display.state=2;display.rotation=rotation;
        java.util.function.BooleanSupplier matches=()->PanelIdentity.startupSecondaryMapped(
                sample,session,now,display,source,width,height,rotation);
        check(matches.getAsBoolean(),"matches physical D1 at its own size before D0 sizing completes");
        secondary.putInt("state",1);secondary.putInt("committed",1);display.state=1;
        check(matches.getAsBoolean(),"the source can be armed while the remapped D1 is still off");
        secondary.putInt("state",3);check(!matches.getAsBoolean(),"never arm while dozing");
        secondary.putInt("state",2);secondary.putInt("committed",2);display.state=2;
        primary.putString("id","local:12345");check(!matches.getAsBoolean(),"a third physical device cannot attest the swap");
        primary.putString("id",destination);
        secondary.putInt("r",(rotation+2)%4);check(!matches.getAsBoolean(),"shell rotation changed");secondary.putInt("r",rotation);
        display.rotation=(rotation+2)%4;check(!matches.getAsBoolean(),"local rotation changed");display.rotation=rotation;
        secondary.putInt("h",1);check(!matches.getAsBoolean(),"stale shell geometry");secondary.putInt("h",height);
        display.width=1;check(!matches.getAsBoolean(),"unready app geometry");display.width=width;
        display.id=0;check(!matches.getAsBoolean(),"do not cover primary");display.id=1;
        primary.putString("id",source);check(!matches.getAsBoolean(),"torn duplicate physical IDs");primary.putString("id",destination);
        secondary.putString("id","unknown");check(!matches.getAsBoolean(),"unknown secondary");secondary.putString("id",source);
        sample.putLong("stamp",now-65);check(!matches.getAsBoolean(),"delayed readback");
        sample.putLong("stamp",now+1);check(!matches.getAsBoolean(),"future readback");sample.putLong("stamp",now);
        sample.putLong("startupSession",session-1);check(!matches.getAsBoolean(),"older leg");sample.putLong("startupSession",session);
        sample.putLong("startupUntil",now);check(!matches.getAsBoolean(),"earlier shell deadline");
        sample.putLong("startupUntil",session+5000);
        sample.putLong("stamp",session+LiveV2SourcePolicy.MAX_LAYER_AGE_MS);check(!PanelIdentity.startupSecondaryMapped(sample,session,session+LiveV2SourcePolicy.MAX_LAYER_AGE_MS,display,
                source,width,height,rotation),"local bound cannot be extended by a later lease");
        SystemClock.now=now;sample.putLong("stamp",now);PanelIdentity.accept(sample);
        Bundle older=new Bundle();older.putLong("stamp",now-1);PanelIdentity.accept(older);
        check(source.equals(PanelIdentity.identity(display)),"older hinge reply cannot overwrite newer display observation");
        PanelIdentity.accept(null);
    }

    private static void captureAtHandoff(boolean inner,boolean landscape) {
        long leg=1000,shutter=1100,now=1150;
        String target=inner?INNER:COVER,other=inner?COVER:INNER;
        int width=inner?2448:1248,height=inner?1848:1972,r=landscape?1:0,slot=inner?1:0;
        int w=landscape?height:width,h=landscape?width:height;
        Bundle pair=new Bundle(),d0=new Bundle(),d1=new Bundle();
        pair.putString("nativeCover",COVER);pair.putString("nativeInner",INNER);pair.putLong("stamp",now);
        pair.putBundle("d0",d0);pair.putBundle("d1",d1);
        d0.putString("id",target);d1.putString("id",other);
        d0.putInt("w",w);d0.putInt("h",h);d0.putInt("r",r);d0.putInt("state",2);d0.putInt("committed",2);
        java.util.function.BooleanSupplier valid=()->PanelIdentity.captureMatches(pair,target,w,h,r,slot,leg,shutter,now);
        check(valid.getAsBoolean(),"native pixels and post-shutter pair are eligible before the next hinge sample");
        check(!PanelIdentity.captureMatches(pair,target,w,h,r,1-slot,leg,shutter,now),"source-role capture is never promoted");
        check(!PanelIdentity.captureMatches(pair,target,w,h,r,slot,shutter+1,shutter,now),"prior-leg shutter is ineligible");
        check(!PanelIdentity.captureMatches(pair,target,w,h,r^2,slot,leg,shutter,now),"rotation mismatch is ineligible");
        check(!PanelIdentity.captureMatches(pair,target,w,h,r,slot,leg,shutter,now+251),"delayed panel evidence is ineligible");
        pair.putLong("stamp",shutter-1);check(!valid.getAsBoolean(),"pre-shutter readback is ineligible");
        pair.putLong("stamp",now+1);check(!valid.getAsBoolean(),"future evidence is ineligible");pair.putLong("stamp",now);
        d0.putInt("state",1);check(!valid.getAsBoolean(),"panel reported OFF");d0.putInt("state",2);
        d0.putInt("committed",1);check(!valid.getAsBoolean(),"panel power change pending");d0.putInt("committed",2);
        d0.putInt("w",inner?1248:2448);d0.putInt("h",inner?1972:1848);
        check(!PanelIdentity.captureMatches(pair,target,d0.getInt("w"),d0.getInt("h"),r,slot,leg,shutter,now),
                "destination ID with departing dimensions is ineligible even when the bitmap fits");
        d0.putInt("w",w);d0.putInt("h",h);
        d1.putString("id",target);check(!valid.getAsBoolean(),"duplicate IDs are ineligible");d1.putString("id",other);
        pair.putString(inner?"nativeCover":"nativeInner","");check(!valid.getAsBoolean(),"unknown peer role is ineligible");
        pair.putString(inner?"nativeCover":"nativeInner",other);
        Bundle newer=new Bundle();newer.putLong("stamp",now+1);PanelIdentity.accept(newer);
        check(!PanelIdentity.acceptCapture(pair,target,w,h,r,slot,leg,shutter,now+2),"a late capture cannot overwrite a newer hinge observation");
        PanelIdentity.accept(null);
    }

    public static void main(String[] args){
        startupCallback(189690180L,0,135,187,216);
        startupCallback(189695204L,1,113,168,209);
        for(boolean landscape:new boolean[]{false,true}) {
            outgoingCallback(308763174L,0,136,162,187,landscape);
            outgoingCallback(308758618L,1,163,216,242,landscape);
        }
        remap(35943839,true);remap(35946499,false);
        remap(35952377,false);remap(35954138,true);remap(35958006,true);
        expect(null,35958006,"");
        startup(false,false);startup(true,false);startup(false,true);startup(true,true);
        for(boolean inner:new boolean[]{false,true})for(boolean landscape:new boolean[]{false,true})captureAtHandoff(inner,landscape);
        System.out.println("LiveV2PanelMappingTest: "+checks+" full-stroke, hold and resume mapping checks passed");
    }

    private static void outgoingCallback(long leg,int origin,int off,int on,int sized,boolean landscape) {
        int w=origin==1?2448:1248,h=origin==1?1848:1972;
        if(landscape){int tmp=w;w=h;h=tmp;}
        String source=origin==1?INNER:COVER, destination=origin==1?COVER:INNER;
        Bundle pair=new Bundle(),primary=new Bundle(),outgoing=new Bundle();
        pair.putBundle("d0",primary);pair.putBundle("d1",outgoing);
        pair.putString("nativeCover",COVER);pair.putString("nativeInner",INNER);
        pair.putLong("startupSession",leg);pair.putLong("startupUntil",leg+800);
        Display view=new Display();
        view.id=1;view.width=w;view.height=h;view.rotation=landscape?1:0;view.state=1;
        primary.putString("id",destination);primary.putInt("w",w);primary.putInt("h",h);
        outgoing.putString("id",source);outgoing.putInt("w",w);outgoing.putInt("h",h);outgoing.putInt("r",view.rotation);
        outgoing.putInt("state",1);outgoing.putInt("committed",1);pair.putLong("stamp",leg+off);
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+off,view),"departing panel OFF at remap");
        pair.putLong("stamp",leg+on);view.state=2;outgoing.putInt("state",2);
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+on,view),"wait for committed outgoing ON");
        outgoing.putInt("committed",2);primary.putInt("state",2);primary.putInt("committed",2);
        check(PanelIdentity.startupOutgoing(pair,leg,origin,leg+on,view),"resume outgoing at first verified native ON");
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+on),"incoming D0 still has the outgoing dimensions");
        primary.putInt("w",origin==1?1248:2448);primary.putInt("h",origin==1?1972:1848);
        pair.putLong("stamp",leg+sized);
        check(PanelIdentity.startupDestination(pair,leg,origin,leg+sized),"destination becomes eligible independently");
        check(!PanelIdentity.startupOutgoing(pair,leg,1-origin,leg+sized,view),"wrong leg origin");
        check(!PanelIdentity.startupOutgoing(pair,leg+sized+1,origin,leg+sized+2,view),"older than new leg");
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+sized+65,view),"stale callback");
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+sized-1,view),"future callback");
        pair.putLong("stamp",leg+800);
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+800,view),"startup acceleration expires");
        pair.putLong("stamp",leg+sized);view.width++;
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+sized,view),"actual D1 size changed");
        view.width--;view.state=3;
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+sized,view),"dozing panel");
        view.state=2;primary.putString("id",source);
        check(!PanelIdentity.startupOutgoing(pair,leg,origin,leg+sized,view),"overlapping identities during reversal");
    }

    private static void startupCallback(long leg,int origin,int off,int on,int sized){
        String destination=origin==0?INNER:COVER,source=origin==0?COVER:INNER;
        Bundle pair=new Bundle(),d0=new Bundle(),d1=new Bundle();
        pair.putBundle("d0",d0);pair.putBundle("d1",d1);
        pair.putString("nativeInner",INNER);pair.putString("nativeCover",COVER);
        pair.putLong("startupSession",leg);pair.putLong("startupUntil",leg+800);
        d0.putString("id",destination);d1.putString("id",source);
        d0.putInt("w",origin==0?1248:2448);d0.putInt("h",origin==0?1972:1848);
        d0.putInt("state",1);d0.putInt("committed",1);pair.putLong("stamp",leg+off);
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+off),"OFF sample from field stroke");
        d0.putInt("state",2);d0.putInt("committed",2);pair.putLong("stamp",leg+on);
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+on),"ON with departing geometry");
        d0.putInt("w",origin==0?2448:1248);d0.putInt("h",origin==0?1848:1972);
        pair.putLong("stamp",leg+sized);
        check(PanelIdentity.startupDestination(pair,leg,origin,leg+sized),"native committed destination and paired peer");
        check(!PanelIdentity.startupDestination(pair,leg,1-origin,leg+sized),"opposite direction");
        check(!PanelIdentity.startupDestination(pair,leg+1,origin,leg+sized),"previous leg callback");
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+sized+65),"stale delivery");
        d0.putInt("committed",1);
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+sized),"requested ON before committed ON");
        d0.putInt("committed",2);d1.putString("id",destination);
        check(!PanelIdentity.startupDestination(pair,leg,origin,leg+sized),"ambiguous peer ID");
    }
}
