package org.duofold.live.experimental.b8;

import android.os.IBinder;
import java.util.concurrent.ConcurrentHashMap;

/** Keep framework handles between checks. Power, keyguard and display state are still read live. */
public final class FrameworkServices {
 private FrameworkServices() {}
 private static final ConcurrentHashMap<String, Endpoint> endpoints = new ConcurrentHashMap<>();

 private static final class Endpoint {
  final String api;
  final IBinder binder;
  final Object service;

  Endpoint(String api, IBinder binder, Object service) {
   this.api = api;
   this.binder = binder;
   this.service = service;
  }

  boolean valid(String requestedApi) {
   return api.equals(requestedApi) && binder.isBinderAlive();
  }
 }

 public static Object service(String name, String api) throws ReflectiveOperationException {
  Endpoint current = endpoints.get(name);
  if (current != null && current.valid(api)) return current.service;
  return reconnect(name, api);
 }

 private static synchronized Object reconnect(String name, String api) throws ReflectiveOperationException {
  Endpoint current = endpoints.get(name);
  if (current != null && current.valid(api)) return current.service;
  IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
    .getMethod("getService", String.class).invoke(null, name);
  Object service = Class.forName(api + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
  if (service != null && binder != null) endpoints.put(name, new Endpoint(api, binder, service));
  else endpoints.remove(name);
  return service;
 }
}
