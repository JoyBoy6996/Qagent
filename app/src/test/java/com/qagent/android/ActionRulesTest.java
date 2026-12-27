package com.qagent.android;
import org.junit.Test;
import static org.junit.Assert.*;
public class ActionRulesTest {
 @Test public void coordinates(){assertTrue(ActionRules.coordinate(0));assertTrue(ActionRules.coordinate(1000));assertFalse(ActionRules.coordinate(-1));assertFalse(ActionRules.coordinate(1001));assertFalse(ActionRules.coordinate(Double.NaN));assertFalse(ActionRules.coordinate(Double.POSITIVE_INFINITY));}
 @Test public void staleFrame(){assertFalse(ActionRules.fresh(100,0));assertFalse(ActionRules.fresh(100,101));assertFalse(ActionRules.fresh(5000,999));assertTrue(ActionRules.fresh(5000,1000));}
 @Test public void text(){assertFalse(ActionRules.text(""));assertFalse(ActionRules.text("a".repeat(2001)));assertFalse(ActionRules.text("a\u0000"));assertTrue(ActionRules.text("Hello 👋"));}
 @Test public void confirmation(){assertTrue(ActionRules.safeNavigation(" Search "));assertFalse(ActionRules.safeNavigation("Send"));assertFalse(ActionRules.safeNavigation("Delete"));assertFalse(ActionRules.safeNavigation("Pay"));assertFalse(ActionRules.safeNavigation(null));}
}
