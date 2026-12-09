package org.duofold.live;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One parser per logcat reader. Only the reader thread uses its matcher. */
final class AngleParser {
 private static final Pattern ANGLE = Pattern.compile("mCurrentAngle(?:=|\\[)([0-9]+(?:\\.[0-9]+)?)");
 private final Matcher matcher = ANGLE.matcher("");
 private final String equalsAction;
 private final String bracketAction;

 AngleParser(String action) {
  equalsAction = "action=" + action + ",";
  bracketAction = "action[" + action + "]";
 }

 Float parse(String line) {
  if (!line.contains("SprWallpaper|FoldInteractive") || !line.contains("onCommand:") ||
      !(line.contains(equalsAction) || line.contains(bracketAction)) ||
      !(line.contains("isVisible=true") || line.contains("isVisible[true]"))) return null;
  if (!matcher.reset(line).find()) return null;
  float angle = Float.parseFloat(matcher.group(1));
  return angle >= 0 && angle <= 180 ? angle : null;
 }

 /** Only the timestamp token is needed. Splitting the whole log line also copied the message. */
 static long epochMillis(String line) {
  int start = 0;
  while (start < line.length() && line.charAt(start) <= ' ') start++;
  int end = start;
  while (end < line.length() && line.charAt(end) > ' ') end++;
  if (start == end) return -1;
  try {
   return (long)(Double.parseDouble(line.substring(start, end)) * 1000);
  } catch (NumberFormatException invalid) {
   return -1;
  }
 }
}
