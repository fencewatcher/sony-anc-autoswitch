package com.fencewatcher.sonyanc.protocol

import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.device.Link
import org.junit.Assert.*
import org.junit.Test

/** Synthetic fixtures built from 13.3.1 serializers, not hardware captures. */
class Xm6Test {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    private fun title(name: String, kind: Int = 0, format: Int = 1) =
        bytes(0xD1, 0xD3, kind, format, name.length) + name.encodeToByteArray() + bytes(2, 65, 66)

    @Test fun functionIdsExcludeVersionBytes() {
        val valid = bytes(7, 0, 3, 0xD3, 0xD4, 0xE7, 2, 0xFF, 0xD1)
        assertEquals(setOf(0xD3, 0xE7, 0xFF), Xm6.functions(valid))
        for (i in valid.indices) assertTrue(Xm6.functions(valid.copyOf(i)).isEmpty())
        assertTrue(Xm6.functions(bytes(7, 1, 1, 0xE7, 0)).isEmpty())
    }

    @Test fun titlesRequireBooleanEnumAndCompleteStrings() {
        val name = "TOUCH_PANEL_SETTING"
        val p = title(name)
        assertEquals(PanelOption.TOUCH, Xm6.option(p, 0xD3))
        assertEquals(PanelOption.SIDETONE, Xm6.option(title("SIDETONE_SETTING"), 0xD3))
        assertNull(Xm6.option(p, 0xD1))
        assertNull(Xm6.option(title(name, kind = 1), 0xD3))
        assertNull(Xm6.option(title(name, format = 0), 0xD3))
        assertNull(Xm6.option(title("MULTIPOINT_SETTING"), 0xD3))
        assertNull(Xm6.option(title(name + "_X"), 0xD3))
        for (i in p.indices) assertNull(Xm6.option(p.copyOf(i), 0xD3))
        assertNull(Xm6.option(p + 0, 0xD3))
    }

    @Test fun panelStatusIsSeparateFromValueAndBoundToSlot() {
        val a = PanelOption.TOUCH
        val s = HeadsetState(panels = mapOf(a to PanelSwitch(0xD3)))
        val live = s.reduce(DeviceEvent.PanelStatus(0xD3, false))
            .reduce(DeviceEvent.PanelValue(0xD3, true)).reduce(DeviceEvent.PanelValue(0xD2, false))
        assertEquals(PanelSwitch(0xD3, false, true), live.panels[a])
        assertTrue(live.withoutLinkReadouts().panels.isEmpty())
        assertArrayEquals(bytes(0xD0, 0xD3, 1), Cmd.panelCapability(0xD3).payload)
        assertArrayEquals(bytes(0xD8, 0xD3, 0, 1), Cmd.panelSet(0xD3, false).payload)
        assertEquals(DeviceEvent.PanelStatus(0xD3, true), Xm6.event(bytes(0xD5, 0xD3, 0)))
        assertEquals(DeviceEvent.PanelValue(0xD3, true), Xm6.event(bytes(0xD9, 0xD3, 0, 0)))
        assertFalse(Cmd.panelGet(0xD3).matches(Frame(Table.T1, 0, bytes(0xD7, 0xD2, 0, 0))))
    }

    @Test fun onlyListedPrioritiesCanBeSelected() {
        val p = bytes(0xE1, 5, 3, 0, 1, 2, 1, 9)
        val modes = Xm6.priorities(p)
        assertEquals(LinkPriority.entries.toSet(), modes)
        for (i in p.indices) assertTrue(Xm6.priorities(p.copyOf(i)).isEmpty())
        assertTrue(Xm6.priorities(bytes(0xE1, 5, 2, 0, 3, 0)).isEmpty())
        assertTrue(Xm6.priorities(bytes(0xE1, 5, 2, 0, 0, 0)).isEmpty())
        val le = LinkPriority.LOW_LATENCY
        val h = HeadsetState(link = Link.CONNECTED, priorities = modes, priority = LinkPriority.QUALITY,
            linkAvailability = DeviceEvent.LinkAvailability(true, false))
        assertTrue(h.canSetPriority(le))
        assertFalse(h.canSetPriority(LinkPriority.QUALITY))
        assertFalse(h.copy(priorityBusy = true).canSetPriority(le))
        assertFalse(h.copy(linkAvailability = DeviceEvent.LinkAvailability(false, true)).canSetPriority(le))
        assertFalse(h.copy(priorities = modes - le).canSetPriority(le))
        assertFalse(h.withoutLinkReadouts().canSetPriority(le))
    }

    @Test fun preferenceStatusAndSwitchingStreamAreDistinct() {
        assertArrayEquals(bytes(0xE8, 5, 2, 0), Cmd.prioritySet(LinkPriority.LOW_LATENCY).payload)
        assertEquals(DeviceEvent.LinkAvailability(true, false), Xm6.event(bytes(0xE3, 5, 0, 1)))
        assertEquals(DeviceEvent.Priority(LinkPriority.LOW_LATENCY), Xm6.event(bytes(0xE7, 5, 2)))
        assertEquals(DeviceEvent.Priority(LinkPriority.STABLE), Xm6.event(bytes(0xE9, 5, 1, 2)))
        assertFalse(Cmd.prioritySet(LinkPriority.STABLE).matches(Frame(Table.T1, 0, bytes(0xE9, 2, 1))))
    }

    @Test fun rejectUnexpectedTablesLengthsAndEnums() {
        for (payload in listOf(bytes(0xD3, 0xD1, 2), bytes(0xD7, 0xD3, 1, 0), bytes(0xD9, 0xD2, 0, 2),
            bytes(0xE3, 5, 0, 2), bytes(0xE7, 5, 3), bytes(0xE9, 5, 1), bytes(0xE9, 5, 1, 3))) {
            assertNull(Decode.frame(Frame(Table.T1, 0, payload)))
        }
        for (payload in listOf(bytes(0xD7, 0xD1, 0, 0), bytes(0xE7, 5, 0), bytes(0xE5, 5, 0, 0))) {
            assertNull(Decode.frame(Frame(Table.T2, 0, payload)))
        }
    }
}
