package ch.elexis.core.findings.util.fhir.transformer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.hl7.fhir.r4.model.ChargeItem;
import org.hl7.fhir.r4.model.ChargeItemDefinition;
import org.hl7.fhir.r4.model.ChargeItemDefinition.ChargeItemDefinitionPriceComponentType;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Period;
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
import ch.elexis.core.model.ICodeElement;
import ch.elexis.core.model.ICustomService;
import ch.elexis.core.model.IService;
import ch.elexis.core.model.Identifiable;
import ch.elexis.core.model.localservice.Constants;
import ch.elexis.core.services.ICodeElementService;
import ch.elexis.core.services.ICodeElementService.CodeElementTyp;
import ch.elexis.core.services.IModelService;
import ch.rgw.tools.Money;

public class ChargeItemDefinitionICodeElementTransformerTest {

	private static final String CODE = "TEST.CID.01";
	private static final String TEXT = "Test Eigenleistung";
	private static final LocalDate VALID_FROM = LocalDate.of(2024, 1, 1);
	private static final LocalDate VALID_TO = LocalDate.of(2026, 12, 31);
	private static final String LAW = "KVG";

	private static IFhirTransformer<ChargeItemDefinition, ICodeElement> transformer;
	private static ICodeElementService codeElementService;

	private ServiceRegistration<ICodeElementFhirContributor> contributorRegistration;
	private ICustomService eigenleistung;

	@BeforeClass
	public static void beforeClass() {
		transformer = AllTransformerTests.getTransformerRegistry()
				.getTransformerFor(ChargeItemDefinition.class, ICodeElement.class);
		assertNotNull(transformer);

		codeElementService = PortableServiceLoader.get(ICodeElementService.class);
		// the Eigenleistung contribution (CodeElementTyp.SERVICE) is available
		assertTrue(codeElementService.getContribution(CodeElementTyp.SERVICE, Constants.TYPE_NAME).isPresent());
	}

	@Before
	public void before() throws Exception {
		IModelService coreModelService = PortableServiceLoader.getCoreModelService();
		eigenleistung = coreModelService.create(ICustomService.class);
		eigenleistung.setCode(CODE);
		eigenleistung.setText(TEXT);
		eigenleistung.setPrice(new Money(123.45));
		coreModelService.save(eigenleistung);

		// insert the test contribution via OSGi
		BundleContext bundleContext = FrameworkUtil.getBundle(getClass()).getBundleContext();
		contributorRegistration = bundleContext.registerService(ICodeElementFhirContributor.class,
				new TestContributor(eigenleistung), null);
		waitForContributorBinding(true);
	}

	@After
	public void after() {
		if (contributorRegistration != null) {
			try {
				contributorRegistration.unregister();
			} catch (IllegalStateException e) {
				// already unregistered
			}
			contributorRegistration = null;
		}
	}

	@Test
	public void testGetFhirObject() {
		Optional<ChargeItemDefinition> result = transformer.getFhirObject(eigenleistung);
		assertTrue(result.isPresent());
		ChargeItemDefinition definition = result.get();

		// id is the Elexis id, not derivable from system and code
		assertEquals(eigenleistung.getId(), definition.getIdElement().getIdPart());
		assertEquals("ChargeItemDefinition", definition.getIdElement().getResourceType());
		assertTrue(definition.getIdentifier().stream()
				.anyMatch(i -> eigenleistung.getId().equals(i.getValue()) && i.getSystem() != null));

		assertEquals("http://elexis.info/fhir/ChargeItemDefinition/service/eigenleistung/" + CODE,
				definition.getUrl());
		assertEquals(PublicationStatus.ACTIVE, definition.getStatus());
		assertEquals(TEXT, definition.getTitle());

		// system and code are carried in the code element
		Coding coding = definition.getCode().getCoding().get(0);
		assertEquals("http://elexis.info/codeelement/service/eigenleistung", coding.getSystem());
		assertEquals(CODE, coding.getCode());
		assertEquals(TEXT, coding.getDisplay());

		// price set by the contributor via ICodeElementFhirContributor.addBasePriceComponent
		assertEquals(1, definition.getPropertyGroup().size());
		assertEquals(1, definition.getPropertyGroup().get(0).getPriceComponent().size());
		assertEquals(ChargeItemDefinitionPriceComponentType.BASE,
				definition.getPropertyGroup().get(0).getPriceComponent().get(0).getType());
		assertEquals(0, BigDecimal.valueOf(200.0)
				.compareTo(definition.getPropertyGroup().get(0).getPriceComponent().get(0).getAmount().getValue()));
		assertEquals("CHF",
				definition.getPropertyGroup().get(0).getPriceComponent().get(0).getAmount().getCurrency());

		// system-specific fields from the contributor
		assertTrue(definition.hasEffectivePeriod());
		assertEquals(VALID_FROM, toLocalDate(definition.getEffectivePeriod().getStart()));
		assertEquals(VALID_TO, toLocalDate(definition.getEffectivePeriod().getEnd()));
		assertEquals(LAW, getExtensionValue(definition, ICodeElementFhirContributor.EXTENSION_LAW_URL));
		assertEquals(List.of("ChargeItemDefinition/parent-1"),
				definition.getDerivedFromUri().stream().map(u -> u.getValue()).toList());
		assertEquals("L", getExtensionValue(definition,
				ICodeElementFhirContributor.EXTENSION_PROPERTY_URL + "/serviceTyp"));
	}

	@Test
	public void testGetLocalObjectByCode() {
		ChargeItemDefinition definition = transformer.getFhirObject(eigenleistung).orElseThrow();

		Optional<ICodeElement> result = transformer.getLocalObject(definition);
		assertTrue(result.isPresent());
		assertEquals(CODE, result.get().getCode());
	}

	@Test
	public void testGetLocalObjectForReference() {
		Optional<? extends Identifiable> result = transformer
				.getLocalObjectForReference("ChargeItemDefinition/" + eigenleistung.getId());
		assertTrue(result.isPresent());
		assertEquals(eigenleistung.getId(), result.get().getId());

		assertTrue(transformer.getLocalObjectForReference("ChargeItemDefinition/unknown-id").isEmpty());
	}

	@Test
	public void testReadOnly() {
		ChargeItemDefinition definition = transformer.getFhirObject(eigenleistung).orElseThrow();
		assertTrue(transformer.createLocalObject(definition).isEmpty());
		assertTrue(transformer.updateLocalObject(definition, eigenleistung).isEmpty());
	}

	@Test
	public void testMatchesTypes() {
		assertTrue(transformer.matchesTypes(ChargeItemDefinition.class, ICodeElement.class));
		assertFalse(transformer.matchesTypes(ChargeItemDefinition.class, IService.class));
		assertFalse(transformer.matchesTypes(ChargeItem.class, ICodeElement.class));
	}

	private void waitForContributorBinding(boolean bound) throws InterruptedException {
		long timeout = 5000;
		while (timeout > 0) {
			Optional<ChargeItemDefinition> definition = transformer.getFhirObject(eigenleistung);
			boolean hasLawExtension = definition.isPresent() && definition.get().getExtension().stream()
					.anyMatch(e -> ICodeElementFhirContributor.EXTENSION_LAW_URL.equals(e.getUrl()));
			if (hasLawExtension == bound) {
				return;
			}
			Thread.sleep(100);
			timeout -= 100;
		}
		fail("Timeout waiting for contributor binding=" + bound);
	}

	private static class TestContributor implements ICodeElementFhirContributor {

		private final ICodeElement element;

		TestContributor(ICodeElement element) {
			this.element = element;
		}

		@Override
		public String getCodeSystemName() {
			return Constants.TYPE_NAME;
		}

		@Override
		public void contributeToChargeItemDefinition(ChargeItemDefinition definition, ICodeElement element) {
			Period effectivePeriod = new Period();
			effectivePeriod.setStart(Date.from(VALID_FROM.atStartOfDay(ZoneId.systemDefault()).toInstant()));
			effectivePeriod.setEnd(Date.from(VALID_TO.atStartOfDay(ZoneId.systemDefault()).toInstant()));
			definition.setEffectivePeriod(effectivePeriod);
			definition.addExtension(ICodeElementFhirContributor.EXTENSION_LAW_URL, new StringType(LAW));
			definition.addDerivedFromUri("ChargeItemDefinition/parent-1");
			definition.addExtension(ICodeElementFhirContributor.EXTENSION_PROPERTY_URL + "/serviceTyp",
					new StringType("L"));
			// contributor takes control of the price via the interface helper
			ICodeElementFhirContributor.addBasePriceComponent(definition, new Money(200.0));
		}

		@Override
		public Optional<ICodeElement> loadById(String id) {
			if (element instanceof Identifiable && ((Identifiable) element).getId().equals(id)) {
				return Optional.of(element);
			}
			return Optional.empty();
		}
	}

	private static String getExtensionValue(ChargeItemDefinition definition, String url) {
		for (Extension extension : definition.getExtension()) {
			if (url.equals(extension.getUrl()) && extension.getValue() instanceof StringType) {
				return ((StringType) extension.getValue()).getValue();
			}
		}
		return null;
	}

	private static LocalDate toLocalDate(Date date) {
		return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
	}
}
