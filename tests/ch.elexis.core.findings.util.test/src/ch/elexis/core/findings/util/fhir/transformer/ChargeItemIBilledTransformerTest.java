package ch.elexis.core.findings.util.fhir.transformer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.hl7.fhir.r4.model.ChargeItem;
import org.hl7.fhir.r4.model.ChargeItem.ChargeItemStatus;
import org.hl7.fhir.r4.model.ChargeItemDefinition;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.StringType;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceRegistration;

import ch.elexis.core.cdi.PortableServiceLoader;
import ch.elexis.core.findings.util.fhir.ICodeElementFhirContributor;
import ch.elexis.core.findings.util.fhir.IFhirTransformer;
import ch.elexis.core.findings.util.fhir.IFhirTransformerException;
import ch.elexis.core.model.IBillable;
import ch.elexis.core.model.IBillableVerifier;
import ch.elexis.core.model.IBilled;
import ch.elexis.core.model.ICodeElement;
import ch.elexis.core.model.IContact;
import ch.elexis.core.model.ICoverage;
import ch.elexis.core.model.ICustomService;
import ch.elexis.core.model.IEncounter;
import ch.elexis.core.model.IMandator;
import ch.elexis.core.model.IPatient;
import ch.elexis.core.model.IPerson;
import ch.elexis.core.model.IUser;
import ch.elexis.core.model.builder.IContactBuilder;
import ch.elexis.core.model.builder.IUserBuilder;
import ch.elexis.core.model.localservice.Constants;
import ch.elexis.core.services.ICodeElementService;
import ch.elexis.core.services.ICodeElementService.CodeElementTyp;
import ch.elexis.core.services.ICodeElementServiceContribution;
import ch.elexis.core.services.IContextService;
import ch.elexis.core.services.IModelService;
import ch.elexis.core.types.Gender;
import ch.rgw.tools.Money;
import ch.rgw.tools.Result;

public class ChargeItemIBilledTransformerTest {

	private static final String CODE = "TEST.CI.01";
	private static final String IDENTIFIER_SYSTEM = "https://example.org/buchung";
	private static final String TARIF_SYSTEM = "https://example.org/tarif";
	private static final LocalDate ENCOUNTER_DATE = LocalDate.of(2026, 6, 15);
	private static final LocalDate PERIOD_FROM = LocalDate.of(2024, 1, 1);
	private static final LocalDate PERIOD_TO = LocalDate.of(2026, 12, 31);
	private static final String TEST_TARIF_SYSTEM = "testtarif";
	private static final String TEST_TARIF_CODE = "L100";

	private static IFhirTransformer<ChargeItem, IBilled> transformer;

	private IModelService coreModelService;
	private IContextService contextService;
	private ICodeElementService codeElementService;

	private ServiceRegistration<ICodeElementFhirContributor> contributorRegistration;
	private ServiceRegistration<ICodeElementServiceContribution> contributionRegistration;

	private IPerson person;
	private IUser user;
	private IMandator mandator;
	private IPatient patient;
	private IPatient otherPatient;
	private ICoverage coverage;
	private IEncounter encounter;
	private ICustomService billable;

	@BeforeClass
	public static void beforeClass() {
		transformer = AllTransformerTests.getTransformerRegistry().getTransformerFor(ChargeItem.class, IBilled.class);
		assertNotNull(transformer);
	}

	@Before
	public void before() {
		coreModelService = PortableServiceLoader.getCoreModelService();
		contextService = PortableServiceLoader.get(IContextService.class);
		codeElementService = PortableServiceLoader.get(ICodeElementService.class);

		person = new IContactBuilder.PersonBuilder(coreModelService, "Test", "User", Gender.MALE).buildAndSave();
		user = new IUserBuilder(coreModelService, "testuser.chargeitem." + System.nanoTime(), person)
				.buildAndSave();
		mandator = new IContactBuilder.MandatorBuilder(coreModelService, "Test", "Mandator").buildAndSave();
		patient = new IContactBuilder.PatientBuilder(coreModelService, "Test", "Patient", LocalDate.of(1990, 1, 1),
				Gender.FEMALE).buildAndSave();
		otherPatient = new IContactBuilder.PatientBuilder(coreModelService, "Other", "Patient",
				LocalDate.of(1991, 1, 1), Gender.MALE).buildAndSave();

		// IEncounter.getPatient() is derived from the coverage
		coverage = coreModelService.create(ICoverage.class);
		coverage.setPatient(patient);
		coreModelService.save(coverage);

		encounter = coreModelService.create(IEncounter.class);
		encounter.setCoverage(coverage);
		encounter.setMandator(mandator);
		encounter.setDate(ENCOUNTER_DATE);
		coreModelService.save(encounter);

		billable = coreModelService.create(ICustomService.class);
		billable.setCode(CODE);
		billable.setText("Testleistung");
		billable.setPrice(new Money(25.0));
		// billing reads the net price (basePrice) via CustomService.getNetPrice()
		billable.setNetPrice(new Money(25.0));
		coreModelService.save(billable);

		contextService.setActiveUser(user);
		contextService.setActiveMandator(mandator);

		BundleContext bundleContext = FrameworkUtil.getBundle(getClass()).getBundleContext();
		contributorRegistration = bundleContext.registerService(ICodeElementFhirContributor.class,
				new TestContributor(), null);
	}

	@After
	public void after() {
		contextService.setActiveMandator(null);
		contextService.setActiveUser(null);
		if (contributorRegistration != null) {
			contributorRegistration.unregister();
			contributorRegistration = null;
		}
		if (contributionRegistration != null) {
			contributionRegistration.unregister();
			contributionRegistration = null;
		}
		if (encounter != null) {
			coreModelService.refresh(encounter, true);
			for (IBilled billed : List.copyOf(encounter.getBilled())) {
				coreModelService.remove(billed);
			}
			coreModelService.remove(encounter);
		}
		if (coverage != null) {
			coreModelService.remove(coverage);
		}
		if (billable != null) {
			coreModelService.remove(billable);
		}
		for (IContact contact : new IContact[] { otherPatient, patient, mandator, person }) {
			if (contact != null) {
				coreModelService.remove(contact);
			}
		}
		if (user != null) {
			coreModelService.remove(user);
		}
	}

	@Test
	public void testCreateAndReadBack() {
		ChargeItem chargeItem = newChargeItem("b1", patient.getId(), encounter.getId(), CODE, 2.0);
		Optional<IBilled> result = transformer.createLocalObject(chargeItem);
		assertTrue(result.isPresent());
		IBilled billed = result.get();
		assertEquals(2.0, billed.getAmount(), 0.0);
		assertEquals(IDENTIFIER_SYSTEM + "|b1",
				billed.getExtInfo(ChargeItemIBilledTransformer.EXTINFO_CHARGEITEM_IDENTIFIER));

		// read back via FHIR
		Optional<ChargeItem> fhir = transformer.getFhirObject(billed);
		assertTrue(fhir.isPresent());
		ChargeItem read = fhir.get();
		assertEquals(ChargeItemStatus.BILLED, read.getStatus());
		assertEquals("Encounter/" + encounter.getId(), read.getContext().getReference());
		assertEquals("Patient/" + patient.getId(), read.getSubject().getReference());
		assertEquals("Practitioner/" + mandator.getId(), read.getPerformer().get(0).getActor().getReference());
		assertEquals(2.0, read.getQuantity().getValue().doubleValue(), 0.0);
		assertTrue(read.hasOccurrenceDateTimeType());
		assertTrue(read.getIdentifier().stream()
				.anyMatch(i -> IDENTIFIER_SYSTEM.equals(i.getSystem()) && "b1".equals(i.getValue())));
		assertEquals(1, read.getDefinitionCanonical().size());
		assertTrue(read.getDefinitionCanonical().get(0).getValue().contains(CODE));
		// price preview extension carries the billed total
		assertTrue(read.getExtension().stream()
				.anyMatch(e -> ChargeItemIBilledTransformer.EXTENSION_TOTAL_PRICE_URL.equals(e.getUrl())));

		// lookup by business identifier
		assertTrue(transformer instanceof ChargeItemIBilledTransformer);
		Optional<IBilled> byIdentifier = ((ChargeItemIBilledTransformer) transformer).getLocalObjectByIdentifier(
				new Identifier().setSystem(IDENTIFIER_SYSTEM).setValue("b1"));
		assertTrue(byIdentifier.isPresent());
		assertEquals(billed.getId(), byIdentifier.get().getId());

		// lookup by fhir id
		ChargeItem withId = new ChargeItem();
		withId.setId("ChargeItem/" + billed.getId());
		assertTrue(transformer.getLocalObject(withId).isPresent());
	}

	@Test
	public void testCreateIsIdempotent() {
		Optional<IBilled> first = transformer
				.createLocalObject(newChargeItem("b-idem", patient.getId(), encounter.getId(), CODE, 2.0));
		assertTrue(first.isPresent());

		Optional<IBilled> repeat = transformer
				.createLocalObject(newChargeItem("b-idem", patient.getId(), encounter.getId(), CODE, 2.0));
		assertTrue(repeat.isPresent());
		assertEquals(first.get().getId(), repeat.get().getId());

		coreModelService.refresh(encounter, true);
		assertEquals(1, encounter.getBilled().size());
	}

	@Test
	public void testConcurrentCreateYieldsSingleBilled() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			CountDownLatch ready = new CountDownLatch(2);
			Callable<Optional<IBilled>> task = () -> {
				ready.countDown();
				ready.await();
				// the elexis context is thread-local, each worker thread needs its own
				contextService.setActiveUser(user);
				return transformer.createLocalObject(
						newChargeItem("b-parallel", patient.getId(), encounter.getId(), CODE, 1.0));
			};
			List<Future<Optional<IBilled>>> futures = pool.invokeAll(List.of(task, task));
			Optional<IBilled> a = futures.get(0).get();
			Optional<IBilled> b = futures.get(1).get();
			assertTrue(a.isPresent());
			assertTrue(b.isPresent());
			assertEquals(a.get().getId(), b.get().getId());

			coreModelService.refresh(encounter, true);
			assertEquals(1, encounter.getBilled().size());
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	public void testMissingMandatoryFields() {
		// no identifier
		ChargeItem noIdentifier = newChargeItem("b-x", patient.getId(), encounter.getId(), CODE, 1.0);
		noIdentifier.getIdentifier().clear();
		assertCreateFails(noIdentifier, "ChargeItem.identifier");

		// no subject
		ChargeItem noSubject = newChargeItem("b-x", patient.getId(), encounter.getId(), CODE, 1.0);
		noSubject.setSubject(null);
		assertCreateFails(noSubject, "ChargeItem.subject");

		// no context
		ChargeItem noContext = newChargeItem("b-x", patient.getId(), encounter.getId(), CODE, 1.0);
		noContext.setContext(null);
		assertCreateFails(noContext, "ChargeItem.context");

		// patient does not belong to the encounter
		ChargeItem wrongPatient = newChargeItem("b-x", otherPatient.getId(), encounter.getId(), CODE, 1.0);
		assertCreateFails(wrongPatient, "ChargeItem.subject");

		// unknown code
		ChargeItem unknownCode = newChargeItem("b-x", patient.getId(), encounter.getId(), "UNKNOWN.CODE", 1.0);
		assertCreateFails(unknownCode, "ChargeItem.code");

		// non-positive quantity
		ChargeItem zeroQuantity = newChargeItem("b-x", patient.getId(), encounter.getId(), CODE, 0.0);
		assertCreateFails(zeroQuantity, "ChargeItem.quantity");

		// no performer
		ChargeItem noPerformer = newChargeItem("b-x", patient.getId(), encounter.getId(), CODE, 1.0);
		noPerformer.getPerformer().clear();
		assertCreateFails(noPerformer, "ChargeItem.performer");

		// nothing was billed
		coreModelService.refresh(encounter, true);
		assertTrue(encounter.getBilled().isEmpty());
	}

	@Test
	public void testQuantityCapRejectedByOptifier() throws Exception {
		registerTestTariffContribution();

		ChargeItem chargeItem = newChargeItem("b-cap", patient.getId(), encounter.getId(), TEST_TARIF_CODE, 4.0);
		IFhirTransformerException e = assertCreateFails(chargeItem, "ChargeItem.quantity");
		assertTrue(e.getMessage(), e.getMessage().contains("höchstens drei Einheiten"));

		// no position was created
		coreModelService.refresh(encounter, true);
		assertTrue(encounter.getBilled().isEmpty());
	}

	@Test
	public void testExpiredCanonicalVersionRejected() {
		IEncounter futureEncounter = coreModelService.create(IEncounter.class);
		futureEncounter.setCoverage(coverage);
		futureEncounter.setMandator(mandator);
		futureEncounter.setDate(LocalDate.of(2030, 1, 1)); // after PERIOD_TO
		coreModelService.save(futureEncounter);
		try {
			ChargeItem chargeItem = newChargeItem("b-exp", patient.getId(), futureEncounter.getId(), CODE, 1.0);
			assertCreateFails(chargeItem, "ChargeItem.definitionCanonical");
		} finally {
			coreModelService.remove(futureEncounter);
		}
	}

	@Test
	public void testMatchesTypes() {
		assertTrue(transformer.matchesTypes(ChargeItem.class, IBilled.class));
	}

	private ChargeItem newChargeItem(String identifierValue, String patientId, String encounterId, String code,
			double quantity) {
		ChargeItem chargeItem = new ChargeItem();
		chargeItem.addIdentifier(new Identifier().setSystem(IDENTIFIER_SYSTEM).setValue(identifierValue));
		chargeItem.setSubject(new Reference("Patient/" + patientId));
		chargeItem.setContext(new Reference("Encounter/" + encounterId));
		CodeableConcept codeConcept = new CodeableConcept();
		codeConcept.addCoding(new Coding(TARIF_SYSTEM, code, "Testleistung"));
		chargeItem.setCode(codeConcept);
		chargeItem.addDefinitionCanonical("https://example.org/tarife/" + code + "|2026");
		chargeItem.setOccurrence(
				new DateTimeType(Date.from(ENCOUNTER_DATE.atStartOfDay(ZoneId.systemDefault()).toInstant())));
		chargeItem.addPerformer().setActor(new Reference("Practitioner/" + mandator.getId()));
		chargeItem.setQuantity(new Quantity(quantity));
		return chargeItem;
	}

	private IFhirTransformerException assertCreateFails(ChargeItem chargeItem, String expectedExpression) {
		try {
			transformer.createLocalObject(chargeItem);
			fail("Expected IFhirTransformerException for " + expectedExpression);
		} catch (IFhirTransformerException e) {
			assertEquals(List.of(expectedExpression), e.getExpression());
			return e;
		}
		return null;
	}

	private void registerTestTariffContribution() throws Exception {
		BundleContext bundleContext = FrameworkUtil.getBundle(getClass()).getBundleContext();
		contributionRegistration = bundleContext.registerService(ICodeElementServiceContribution.class,
				new TestTariffContribution(), null);
		// wait for the greedy multiple reference to pick up the contribution
		long timeout = 5000;
		while (timeout > 0) {
			if (codeElementService.loadFromString(TEST_TARIF_SYSTEM, TEST_TARIF_CODE, null).isPresent()) {
				return;
			}
			Thread.sleep(100);
			timeout -= 100;
		}
		fail("Timeout waiting for test tariff contribution binding");
	}

	private static Object defaultValue(Class<?> type) {
		if (!type.isPrimitive() || type == void.class) {
			return null;
		}
		if (type == boolean.class) {
			return false;
		}
		if (type == long.class) {
			return 0L;
		}
		if (type == float.class) {
			return 0f;
		}
		if (type == double.class) {
			return 0d;
		}
		if (type == char.class) {
			return '\0';
		}
		return 0;
	}

	/**
	 * A billable of a test tariff system whose verifier enforces the per-encounter
	 * quantity cap (max 3 units), standing in for a tariff optifier limitation.
	 */
	private static class TestTariffContribution implements ICodeElementServiceContribution {

		@Override
		public String getSystem() {
			return TEST_TARIF_SYSTEM;
		}

		@Override
		public CodeElementTyp getTyp() {
			return CodeElementTyp.SERVICE;
		}

		@Override
		public Optional<ICodeElement> loadFromCode(String code, Map<Object, Object> context) {
			if (TEST_TARIF_CODE.equals(code)) {
				return Optional.of(createCappedBillable());
			}
			return Optional.empty();
		}

		@Override
		public List<ICodeElement> getElements(Map<Object, Object> context) {
			return List.of(createCappedBillable());
		}

		private static IBillable createCappedBillable() {
			IBillableVerifier verifier = (IBillableVerifier) Proxy.newProxyInstance(
					TestTariffContribution.class.getClassLoader(), new Class<?>[] { IBillableVerifier.class },
					(proxy, method, args) -> {
						if ("verifyAdd".equals(method.getName())) {
							double amount = (Double) args[2];
							if (amount > 3) {
								return new Result<IBillable>(Result.SEVERITY.WARNING, 1,
										TEST_TARIF_CODE + " erlaubt höchstens drei Einheiten je Konsultation.",
										null, false);
							}
							return Result.OK();
						}
						if ("verify".equals(method.getName())) {
							return Result.OK();
						}
						return defaultValue(method.getReturnType());
					});
			return (IBillable) Proxy.newProxyInstance(TestTariffContribution.class.getClassLoader(),
					new Class<?>[] { IBillable.class }, (proxy, method, args) -> {
						switch (method.getName()) {
						case "getCode":
							return TEST_TARIF_CODE;
						case "getCodeSystemName":
							return TEST_TARIF_SYSTEM;
						case "getText":
							return "Testleistung";
						case "getVerifier":
							return verifier;
						case "toString":
							return "TestBillable[" + TEST_TARIF_CODE + "]";
						case "hashCode":
							return System.identityHashCode(proxy);
						case "equals":
							return proxy == args[0];
						default:
							return defaultValue(method.getReturnType());
						}
					});
		}
	}

	/**
	 * Contributes the effective period used for the definitionCanonical version
	 * check of the test code element (Eigenleistung system).
	 */
	private static class TestContributor implements ICodeElementFhirContributor {

		@Override
		public String getCodeSystemName() {
			return Constants.TYPE_NAME;
		}

		@Override
		public void contributeToChargeItemDefinition(ChargeItemDefinition definition, ICodeElement element) {
			Period effectivePeriod = new Period();
			effectivePeriod.setStart(Date.from(PERIOD_FROM.atStartOfDay(ZoneId.systemDefault()).toInstant()));
			effectivePeriod.setEnd(Date.from(PERIOD_TO.atStartOfDay(ZoneId.systemDefault()).toInstant()));
			definition.setEffectivePeriod(effectivePeriod);
			definition.addExtension(ICodeElementFhirContributor.EXTENSION_LAW_URL, new StringType("KVG"));
		}

		@Override
		public Optional<ICodeElement> loadById(String id) {
			return Optional.empty();
		}
	}
}