package app.bansho.model

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class OrderKeyAndClockTest {

    @Test
    fun `appending keeps keys short and ascending`() {
        var key = OrderKey.FIRST
        val keys = mutableListOf(key)
        repeat(2_000) {
            key = OrderKey.after(key)
            keys += key
        }

        assertThat(keys).isInOrder()
        assertThat(keys.toSet()).hasSize(keys.size)
        assertThat(keys.maxOf { it.length }).isEqualTo(4)
    }

    @Test
    fun `prepending keeps keys short and descending`() {
        var key = OrderKey.FIRST
        val keys = mutableListOf(key)
        repeat(2_000) {
            key = OrderKey.before(key)
            keys += key
        }

        assertThat(keys.reversed()).isInOrder()
        assertThat(keys.maxOf { it.length }).isEqualTo(4)
    }

    @Test
    fun `between produces a key strictly inside the two neighbours`() {
        val a = OrderKey.FIRST
        val b = OrderKey.after(a)

        val mid = OrderKey.between(a, b)

        assertThat(mid).isGreaterThan(a)
        assertThat(mid).isLessThan(b)
        assertThat(OrderKey.isValid(mid)).isTrue()
    }

    @Test
    fun `repeated insertion at the same spot never runs out of room`() {
        val low = OrderKey.FIRST
        var high = OrderKey.after(low)
        repeat(300) {
            val mid = OrderKey.between(low, high)
            assertThat(mid).isGreaterThan(low)
            assertThat(mid).isLessThan(high)
            high = mid
        }
        var floor = low
        val ceiling = OrderKey.after(low)
        repeat(300) {
            val mid = OrderKey.between(floor, ceiling)
            assertThat(mid).isGreaterThan(floor)
            assertThat(mid).isLessThan(ceiling)
            floor = mid
        }
    }

    @Test
    fun `appending after an inserted key steps the counter instead of growing`() {
        val a = OrderKey.FIRST
        val inserted = OrderKey.between(a, OrderKey.after(a))

        val next = OrderKey.after(inserted)

        assertThat(next).isGreaterThan(inserted)
        assertThat(next.length).isEqualTo(4)
    }

    @Test
    fun `open ended bounds work on both sides`() {
        val first = OrderKey.between(null, null)

        assertThat(OrderKey.between(null, first)).isLessThan(first)
        assertThat(OrderKey.between(first, null)).isGreaterThan(first)
        assertThat(OrderKey.after(null)).isEqualTo(OrderKey.FIRST)
        assertThat(OrderKey.before(null)).isEqualTo(OrderKey.FIRST)
    }

    @Test
    fun `between refuses bounds in the wrong order`() {
        assertThrows(IllegalArgumentException::class.java) { OrderKey.between("b", "a") }
        assertThrows(IllegalArgumentException::class.java) { OrderKey.between("a", "a") }
    }

    @Test
    fun `validity only admits the key alphabet`() {
        assertThat(OrderKey.isValid("V000")).isTrue()
        assertThat(OrderKey.isValid("")).isFalse()
        assertThat(OrderKey.isValid("V0-0")).isFalse()
    }

    @Test
    fun `clock stamps always increase even when time stands still`() {
        val clock = HlcClock(wallClock = { 1_000L })

        val stamps = List(1_000) { clock.tick() }

        assertThat(stamps).isInStrictOrder()
        assertThat(HlcClock.millisOf(stamps.first())).isEqualTo(1_000L)
    }

    @Test
    fun `clock survives the wall clock going backwards`() {
        var now = 5_000L
        val clock = HlcClock(wallClock = { now })
        val before = clock.tick()

        now = 1_000L
        val after = clock.tick()

        assertThat(after).isGreaterThan(before)
    }

    @Test
    fun `clock moves past a stamp observed from another device`() {
        val clock = HlcClock(wallClock = { 1_000L })
        val remote = HlcClock.pack(9_000L, 7)

        clock.observe(remote)

        assertThat(clock.tick()).isGreaterThan(remote)
        assertThat(clock.latest).isGreaterThan(remote)
    }

    @Test
    fun `clock resumes from a persisted stamp`() {
        val persisted = HlcClock.pack(50_000L, 3)
        val clock = HlcClock(initial = persisted, wallClock = { 10L })

        assertThat(clock.tick()).isGreaterThan(persisted)
    }

    @Test
    fun `stamp packing round trips and a full counter carries into time`() {
        val stamp = HlcClock.pack(123_456L, 42)

        assertThat(HlcClock.millisOf(stamp)).isEqualTo(123_456L)
        assertThat(HlcClock.counterOf(stamp)).isEqualTo(42)

        val clock = HlcClock(initial = HlcClock.pack(2_000L, 0xFFFF), wallClock = { 0L })
        val next = clock.tick()
        assertThat(HlcClock.millisOf(next)).isEqualTo(2_001L)
        assertThat(HlcClock.counterOf(next)).isEqualTo(0)
    }

    @Test
    fun `ids are version 7 uuids with the time up front`() {
        val id = Ids.format(0x0123456789ABL, ByteArray(16) { 0xFF.toByte() })

        assertThat(id).isEqualTo("01234567-89ab-7fff-bfff-ffffffffffff")
        assertThat(Ids.isValid(id)).isTrue()
    }

    @Test
    fun `generated ids are unique and sort by creation time`() {
        val early = Ids.next(nowMillis = 1_000_000L)
        val late = Ids.next(nowMillis = 2_000_000L)
        val many = List(5_000) { Ids.next() }

        assertThat(early).isLessThan(late)
        assertThat(many.toSet()).hasSize(many.size)
        assertThat(many.all(Ids::isValid)).isTrue()
    }

    @Test
    fun `id validation rejects malformed text`() {
        assertThat(Ids.isValid("not-a-uuid")).isFalse()
        assertThat(Ids.isValid("01234567-89AB-7fff-bfff-ffffffffffff")).isFalse()
        assertThat(Ids.isValid("0123456789ab-7fff-bfff-ffffffffffff-ab")).isFalse()
    }

    @Test
    fun `undo stack moves edits between the two sides`() {
        val stack = UndoStack<String>()
        stack.record("a")
        stack.record("b")

        assertThat(stack.takeUndo()).isEqualTo("b")
        assertThat(stack.canRedo).isTrue()
        assertThat(stack.takeRedo()).isEqualTo("b")
        assertThat(stack.takeRedo()).isNull()
        assertThat(stack.takeUndo()).isEqualTo("b")
        assertThat(stack.takeUndo()).isEqualTo("a")
        assertThat(stack.takeUndo()).isNull()
        assertThat(stack.canUndo).isFalse()
    }

    @Test
    fun `recording a new edit discards the redo side`() {
        val stack = UndoStack<String>()
        stack.record("a")
        stack.takeUndo()

        stack.record("b")

        assertThat(stack.canRedo).isFalse()
        assertThat(stack.takeUndo()).isEqualTo("b")
    }

    @Test
    fun `undo stack forgets the oldest edits past its capacity`() {
        val stack = UndoStack<Int>(capacity = 3)
        for (i in 1..5) stack.record(i)

        assertThat(stack.takeUndo()).isEqualTo(5)
        assertThat(stack.takeUndo()).isEqualTo(4)
        assertThat(stack.takeUndo()).isEqualTo(3)
        assertThat(stack.takeUndo()).isNull()
    }
}
