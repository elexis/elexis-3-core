package ch.elexis.core.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Optional;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import ch.elexis.core.model.billable.DiscountBillable;
import ch.elexis.core.model.billable.DiscountBillableOptifier;
import ch.elexis.core.model.test.StoreToStringServiceHolder;
import ch.elexis.core.test.AbstractTest;
import ch.rgw.tools.Result;

public class DiscountBillableTest extends AbstractTest {

	@Override
	@Before
	public void before() {
		super.before();
		super.createLocalArticle();
		super.createEncounter();
		super.createUserSetActiveInContext();
	}

	@Override
	@After
	public void after() {
		super.after();
	}

	@Test
	public void storeToStringRoundtrip() {
		DiscountBillable discount = new DiscountBillable(localArticle, -1500);
		Optional<String> storeToString = StoreToStringServiceHolder.get().storeToString(discount);
		assertTrue(storeToString.isPresent());
		assertEquals("ch.elexis.core.model.billable.DiscountBillable::F-1500", storeToString.get());

		// must fit the persistence limits of the verrechnet reference columns and contain a single separator
		String[] split = storeToString.get().split("::");
		assertEquals(2, split.length);
		assertTrue(split[0].length() <= 80); // KLASSE varchar(80)
		assertTrue(split[1].length() <= 25); // LEISTG_CODE varchar(25)

		Optional<Identifiable> loaded = StoreToStringServiceHolder.get().loadFromString(storeToString.get());
		assertTrue(loaded.isPresent());
		assertTrue(loaded.get() instanceof DiscountBillable);
		assertEquals(-1500, ((DiscountBillable) loaded.get()).getAmountCents());
		assertEquals("F-1500", ((DiscountBillable) loaded.get()).getCode());
	}

	@Test
	public void billDiscount() {
		DiscountBillable discount = new DiscountBillable(localArticle, -1500);
		Result<IBilled> result = new DiscountBillableOptifier(coreModelService, contextService)
				.add(discount, encounter, 1);
		assertTrue(result.toString(), result.isOK());
		IBilled billed = result.get();
		assertEquals(-1500, billed.getPoints());
		assertEquals(-15.0, billed.getTotal().doubleValue(), 0.001);
		assertEquals("F-1500", billed.getCode());

		// resolvable via IBilled.getBillable
		IBillable resolved = billed.getBillable();
		assertTrue(resolved instanceof DiscountBillable);
		assertEquals(-1500, ((DiscountBillable) resolved).getAmountCents());

		// referenced article persisted on the billed
		Optional<IArticle> target = DiscountBillable.getTargetArticle(billed);
		assertTrue(target.isPresent());
		assertEquals(localArticle.getId(), target.get().getId());

		// last amount persisted on the article, usable as proposal
		Optional<DiscountBillable> proposal = DiscountBillable.getLastDiscount(localArticle);
		assertTrue(proposal.isPresent());
		assertEquals(-1500, proposal.get().getAmountCents());
		assertEquals(localArticle.getId(), proposal.get().getArticle().getId());

		// still resolvable after a fresh load from the database
		Optional<IBilled> reloaded = coreModelService.load(billed.getId(), IBilled.class, true, true);
		assertTrue(reloaded.isPresent());
		IBillable resolvedReloaded = reloaded.get().getBillable();
		assertTrue(resolvedReloaded instanceof DiscountBillable);
		assertEquals(-1500, ((DiscountBillable) resolvedReloaded).getAmountCents());
	}
}
