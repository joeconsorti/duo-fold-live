package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class AngleParserTest {
 private static final String PREFIX="1781224012.345  421  433 V SprWallpaper|FoldInteractive: onCommand: ";
 private final AngleParser parser=new AngleParser("duo_session");

 @Test public void acceptsBothSamsungLayoutsAndDoesNotCarryAValueAcrossLines(){
  assertEquals(38.5f,parser.parse(PREFIX+"action=duo_session, mCurrentAngle=38.5 isVisible=true"),0);
  assertNull(parser.parse(PREFIX+"action=duo_session, mCurrentAngle=bad isVisible=true"));
  assertEquals(180f,parser.parse(PREFIX+"action[duo_session] isVisible[true] mCurrentAngle[180]"),0);
  assertNull(parser.parse(PREFIX+"action[old_session] isVisible[true] mCurrentAngle[38]"));
  assertNull(parser.parse(PREFIX+"action[duo_session] isVisible[false] mCurrentAngle[38]"));
  assertNull(parser.parse(PREFIX+"action[duo_session] isVisible[true] mCurrentAngle[181]"));
 }

 @Test public void readsTheLogcatEpochWithoutConsumingTheMessageBody(){
  assertEquals(1781224012345L,AngleParser.epochMillis(" \t"+PREFIX+"mCurrentAngle=27"));
  assertEquals(1781224012345L,AngleParser.epochMillis("1781224012.345678\t421 433 V"));
  assertEquals(-1,AngleParser.epochMillis("unparseable 123456.45"));
  assertEquals(-1,AngleParser.epochMillis("   "));
 }
}
