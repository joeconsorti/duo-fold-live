package org.duofold.live.wallpaperlayer;

import org.duofold.live.LiveV2SourcePolicy;

/** Physical ownership reported by the native V2 controller after it settles. */
record SettledPhotoPanels(String active, String parked) {
 static SettledPhotoPanels from(String active, String parked) {
  return LiveV2SourcePolicy.localPanel(active) && LiveV2SourcePolicy.localPanel(parked)
      && !active.equals(parked) ? new SettledPhotoPanels(active, parked) : null;
 }

 boolean matches(String primary, String secondary) {
  return active.equals(primary) && parked.equals(secondary);
 }
}
