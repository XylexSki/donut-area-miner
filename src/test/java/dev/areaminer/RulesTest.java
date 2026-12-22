package dev.areaminer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.areaminer.Safety.Action;
import dev.areaminer.Safety.Limits;
import dev.areaminer.Safety.Snapshot;
import dev.areaminer.action.Eater;
import dev.areaminer.command.Prices;
import dev.areaminer.command.PurchaseGuard;
import dev.areaminer.config.Config.OnProblem;
import java.util.List;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class RulesTest {
	private static final Limits LIMITS = new Limits(10, 2, 1, OnProblem.PAUSE);

	private static Action check(Snapshot snapshot) {
		return Safety.check(snapshot, LIMITS).action();
	}

	@Test
	void pausesAndStopsForTheRightReasons() {
		assertEquals(Action.RUN, check(new Snapshot(true, 20, false, false, true, 5000, true, 5)));
		assertEquals(Action.STOP, check(new Snapshot(false, 0, false, false, true, 5000, true, 5)), "dead");
		assertEquals(Action.STOP, check(new Snapshot(true, 10, false, false, true, 5000, true, 5)), "low health");
		assertEquals(Action.STOP, check(new Snapshot(true, 20, true, false, true, 5000, true, 5)), "lava");
		assertEquals(Action.PAUSE, check(new Snapshot(true, 20, false, true, true, 5000, true, 5)), "menu");
		assertEquals(Action.PAUSE, check(new Snapshot(true, 20, false, false, false, 5000, true, 5)), "window not active");
		assertEquals(Action.PAUSE, check(new Snapshot(true, 20, false, false, true, 1999, true, 5)), "input just released");
		assertEquals(Action.PAUSE, check(new Snapshot(true, 20, false, false, true, 5000, false, 5)), "no tool");
		assertEquals(Action.PAUSE, check(new Snapshot(true, 20, false, false, true, 5000, true, 0)), "inventory full");
	}

	@Test
	void zeroInputWaitStillPausesWhileAKeyIsHeld() {
		Limits none = new Limits(0, 0, 0, OnProblem.STOP);
		assertEquals(Action.PAUSE, Safety.check(new Snapshot(true, 20, false, false, true, 0, true, 0), none).action());
		assertEquals(Action.RUN, Safety.check(new Snapshot(true, 1, false, false, true, 50, true, 0), none).action());
		assertEquals(Action.STOP, Safety.check(new Snapshot(true, 20, false, false, true, 50, false, 0), none).action());
	}

	@Test
	void eatsAtOrBelowTheLimit() {
		assertTrue(Eater.hungry(12, 12));
		assertFalse(Eater.hungry(13, 12));
		assertFalse(Eater.hungry(0, 0), "0 turns it off");
	}

	private static OptionalDouble price(int count, String... lines) {
		return Prices.highest(List.of(lines), Prices.DEFAULT_PATTERN, count);
	}

	@Test
	void readsCommonPriceFormats() {
		assertEquals(1234567, price(1, "Price: $1,234,567").orElseThrow());
		assertEquals(670000, price(1, "$670K").orElseThrow());
		assertEquals(1_250_000, price(1, "Cost $1.25m now").orElseThrow());
		assertEquals(64.5, price(1, "Buy for $64.50.").orElseThrow());
		assertEquals(640, price(64, "Stone", "Each: $10", "Total $640").orElseThrow());
		assertEquals(640, price(64, "$10 each").orElseThrow());
	}

	@Test
	void refusesPricesItCannotReadForSure() {
		assertTrue(price(1, "Diamond", "Seller: Alex").isEmpty());
		assertTrue(price(1, "$1.200").isEmpty(), "1.2 or 1200?");
		assertTrue(price(1, "$1.200.000").isEmpty());
		assertTrue(price(1, "$5T").isEmpty(), "unknown suffix");
		assertTrue(price(1, "$10", "$3Q").isEmpty(), "one unclear price spoils the listing");
	}

	@Test
	void onlyBuysWithinTheLimit() {
		assertTrue(PurchaseGuard.affordable(OptionalDouble.of(670000), 670000));
		assertFalse(PurchaseGuard.affordable(OptionalDouble.of(670001), 670000));
		assertFalse(PurchaseGuard.affordable(OptionalDouble.empty(), 670000));
	}

	@Test
	void limitsRepeatedCommands() {
		PurchaseGuard guard = new PurchaseGuard();
		assertNull(guard.refuse(0, 2, 30));
		guard.recordTry(0);
		assertNotNull(guard.refuse(29_999, 2, 30), "cooldown");
		assertNull(guard.refuse(30_000, 2, 30));
		guard.recordTry(30_000);
		assertNotNull(guard.refuse(999_999, 2, 30), "tries used up");
	}

	@Test
	void anUnclearPurchaseLocksTheShop() {
		PurchaseGuard guard = new PurchaseGuard();
		guard.recordTry(0);
		guard.lock();
		assertNotNull(guard.refuse(999_999, 20, 5));
	}
}
