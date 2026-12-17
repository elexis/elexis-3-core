package ch.elexis.core.findings.util.fhir.transformer;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.eclipse.core.runtime.IStatus;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.ChargeItem;
import org.hl7.fhir.r4.model.ChargeItem.ChargeItemPerformerComponent;
import org.hl7.fhir.r4.model.ChargeItem.ChargeItemStatus;
import org.hl7.fhir.r4.model.ChargeItemDefinition;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Identifier;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Quantity;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicyOption;

import ca.uhn.fhir.model.api.Include;
import ca.uhn.fhir.model.primitive.IdDt;
import ca.uhn.fhir.rest.api.SummaryEnum;
import ch.elexis.core.exceptions.AccessControlException;
import ch.elexis.core.findings.util.fhir.ICodeElementFhirContributor;
import ch.elexis.core.findings.util.fhir.IFhirTransformer;
import ch.elexis.core.findings.util.fhir.IFhirTransformerException;
import ch.elexis.core.findings.util.fhir.transformer.helper.CodeSystemUtil;
import ch.elexis.core.findings.util.fhir.transformer.helper.FhirUtil;
import ch.elexis.core.model.IArticle;
import ch.elexis.core.model.IBillable;
import ch.elexis.core.model.IBilled;
import ch.elexis.core.model.ICodeElement;
import ch.elexis.core.model.IEncounter;
import ch.elexis.core.model.IMandator;
import ch.elexis.core.model.IPatient;
import ch.elexis.core.services.IBillingService;
import ch.elexis.core.services.ICodeElementService;
import ch.elexis.core.services.ICodeElementServiceContribution;
import ch.elexis.core.services.IContextService;
import ch.elexis.core.services.IModelService;
import ch.elexis.core.status.StatusUtil;
import ch.rgw.tools.Result;
import io.quarkus.arc.All;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;

@Dependent
@Component(property = IFhirTransformer.TRANSFORMERID + "=ChargeItem.IBilled")
public class ChargeItemIBilledTransformer implements IFhirTransformer<ChargeItem, IBilled> {

	/**
	 * ExtInfo key on {@link IBilled} storing the business identifier of the
	 * ChargeItem as {@code system|value}
	 */
	public static final String EXTINFO_CHARGEITEM_IDENTIFIER = "fhir.chargeitem.identifier";

	/**
	 * Extension URL carrying the total price preview of a ChargeItem
	 */
	public static final String EXTENSION_TOTAL_PRICE_URL = "http://elexis.info/fhir/StructureDefinition/chargeitem-total-price";

	private static final int HTTP_UNPROCESSABLE = 422;

	@Inject
	@Reference(target = "(" + IModelService.SERVICEMODELNAME + "=ch.elexis.core.model)")
	IModelService coreModelService;

	@Inject
	@Reference
	IBillingService billingService;

	@Inject
	@Reference
	ICodeElementService codeElementService;

	@Inject
	@Reference
	IContextService contextService;

	@Inject
	@All
	@Reference(cardinality = ReferenceCardinality.MULTIPLE, policyOption = ReferencePolicyOption.GREEDY)
	private volatile List<ICodeElementFhirContributor> contributors;

	@Override
	public Optional<ChargeItem> getFhirObject(IBilled localObject, SummaryEnum summaryEnum, Set<Include> includes) {

		ChargeItem chargeItem = new ChargeItem();
		chargeItem.setId(new IdDt("ChargeItem", localObject.getId(), Long.toString(localObject.getLastupdate())));

		chargeItem.setStatus(ChargeItemStatus.BILLED);

		IEncounter encounter = localObject.getEncounter();
		if (encounter != null) {
			chargeItem.setContext(FhirUtil.getReference(encounter));
			if (encounter.getPatient() != null) {
				chargeItem.setSubject(FhirUtil.getReference(encounter.getPatient()));
			}
			if (encounter.getDate() != null) {
				chargeItem.setOccurrence(new DateTimeType(
						Date.from(encounter.getDate().atStartOfDay(ZoneId.systemDefault()).toInstant())));
			}
			if (encounter.getMandator() != null) {
				chargeItem.addPerformer().setActor(FhirUtil.getReference(encounter.getMandator()));
			}
		}

		Object extIdentifier = localObject.getExtInfo(EXTINFO_CHARGEITEM_IDENTIFIER);
		if (extIdentifier instanceof String s) {
			int sep = s.indexOf('|');
			if (sep > 0) {
				Identifier identifier = new Identifier();
				identifier.setSystem(s.substring(0, sep));
				identifier.setValue(s.substring(sep + 1));
				chargeItem.addIdentifier(identifier);
			}
		}
		chargeItem.addIdentifier(getElexisObjectIdentifier(localObject));

		CodeableConcept code = new CodeableConcept();
		chargeItem.setCode(code);

		IBillable billable = localObject.getBillable();
		if (billable instanceof IArticle) {
			IArticle article = ((IArticle) billable);
			String gtin = article.getGtin();
			if (StringUtils.isNotBlank(gtin)) {
				code.addCoding(CodeSystemUtil.getGtinCoding(gtin));
			}
			// chargeItem.setProduct(code);
		}

		code.addCoding(CodeSystemUtil.getCodeElementCoding(codeElementService, billable));

		String canonicalUrl = getCanonicalUrl(billable);
		if (canonicalUrl != null) {
			chargeItem.addDefinitionCanonical(canonicalUrl);
		}

		chargeItem.setQuantity(new Quantity(localObject.getAmount()));

		if (localObject.getTotal() != null) {
			chargeItem.addExtension(EXTENSION_TOTAL_PRICE_URL, FhirUtil.toFhir(localObject.getTotal()));
		}

		return Optional.of(chargeItem);
	}

	@Override
	public Optional<IBilled> getLocalObject(ChargeItem fhirObject) {
		String id = fhirObject.getIdElement().getIdPart();
		if (id != null && !id.isEmpty()) {
			return coreModelService.load(id, IBilled.class);
		}
		return Optional.empty();
	}

	/**
	 * Find the local {@link IBilled} for a business {@link Identifier}, used for
	 * idempotent creates (If-None-Exist semantics).
	 *
	 * @param identifier
	 * @return
	 */
	public Optional<IBilled> getLocalObjectByIdentifier(Identifier identifier) {
		if (identifier == null || StringUtils.isBlank(identifier.getSystem())
				|| StringUtils.isBlank(identifier.getValue())) {
			return Optional.empty();
		}
		String identifierKey = getIdentifierKey(identifier);
		try {
			for (IBilled billed : coreModelService.findAll(IBilled.class)) {
				if (identifierKey.equals(billed.getExtInfo(EXTINFO_CHARGEITEM_IDENTIFIER))) {
					return Optional.of(billed);
				}
			}
		} catch (AccessControlException e) {
			return Optional.empty();
		}
		return Optional.empty();
	}

	@Override
	public Optional<IBilled> updateLocalObject(ChargeItem fhirObject, IBilled localObject) {

		assertMandator(fhirObject, localObject.getEncounter().getMandator());

		Quantity quantity = fhirObject.getQuantity();
		IStatus status = billingService.changeAmountValidated(localObject, quantity.getValue().doubleValue());
		if (!status.isOK()) {
			throw new IFhirTransformerException(StatusUtil.getSeverityString(status.getSeverity()), status.getMessage(),
					status.getCode(), List.of("ChargeItem.quantity"));
		}

		// TODO what is updatable?

		return Optional.of(localObject);
	}

	@Override
	public Optional<IBilled> createLocalObject(ChargeItem fhirObject) {

		Identifier identifier = assertIdentifier(fhirObject);
		IEncounter encounter = assertEncounter(fhirObject);
		assertSubject(fhirObject, encounter);
		IBillable billable = assertBillable(fhirObject);
		assertDefinitionCanonical(fhirObject, billable, encounter);
		double amount = assertQuantity(fhirObject);
		assertMandator(fhirObject);

		String identifierKey = getIdentifierKey(identifier);
		// lock on the interned identifier key: identical (parallel) requests for the
		// same business identifier are serialized, guaranteeing a single booking
		synchronized (identifierKey.intern()) {
			// idempotency: identical repeat of the same booking returns the existing entry
			Optional<IBilled> existing = findByIdentifier(encounter, identifierKey);
			if (existing.isPresent()) {
				return existing;
			}

			Result<IBilled> result = billingService.bill(billable, encounter, amount);
			if (!result.isOK() || result.get() == null) {
				// tariff rule violation (e.g. quantity cap) reported by the optifier
				throw new IFhirTransformerException("ERROR", result.getCombinedMessages(), HTTP_UNPROCESSABLE,
						List.of("ChargeItem.quantity"));
			}

			IBilled billed = result.get();
			billed.setExtInfo(EXTINFO_CHARGEITEM_IDENTIFIER, identifierKey);
			coreModelService.save(billed);
			return Optional.of(billed);
		}
	}

	private static String getIdentifierKey(Identifier identifier) {
		return identifier.getSystem() + "|" + identifier.getValue();
	}

	private Optional<IBilled> findByIdentifier(IEncounter encounter, String identifierKey) {
		if (encounter == null) {
			return Optional.empty();
		}
		for (IBilled billed : encounter.getBilled()) {
			if (identifierKey.equals(billed.getExtInfo(EXTINFO_CHARGEITEM_IDENTIFIER))) {
				return Optional.of(billed);
			}
		}
		return Optional.empty();
	}

	private Identifier assertIdentifier(ChargeItem fhirObject) {
		List<Identifier> identifiers = fhirObject.getIdentifier();
		if (identifiers.isEmpty()) {
			throw new IFhirTransformerException("ERROR", "Missing identifier", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.identifier"));
		}
		Identifier identifier = identifiers.get(0);
		if (StringUtils.isBlank(identifier.getSystem()) || StringUtils.isBlank(identifier.getValue())) {
			throw new IFhirTransformerException("ERROR", "Identifier requires system and value", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.identifier"));
		}
		return identifier;
	}

	private void assertSubject(ChargeItem fhirObject, IEncounter encounter) {
		String patientId = fhirObject.getSubject() == null ? null
				: fhirObject.getSubject().getReferenceElement().getIdPart();
		if (StringUtils.isBlank(patientId)) {
			throw new IFhirTransformerException("ERROR", "Missing subject", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.subject"));
		}
		IPatient patient = coreModelService.load(patientId, IPatient.class).orElse(null);
		if (patient == null) {
			throw new IFhirTransformerException("ERROR", "Unresolvable patient " + patientId, HTTP_UNPROCESSABLE,
					List.of("ChargeItem.subject"));
		}
		IPatient encounterPatient = encounter.getPatient();
		if (encounterPatient == null || !StringUtils.equals(encounterPatient.getId(), patient.getId())) {
			throw new IFhirTransformerException("ERROR", "Patient does not belong to the encounter", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.subject"));
		}
	}

	private void assertDefinitionCanonical(ChargeItem fhirObject, IBillable billable, IEncounter encounter) {
		List<CanonicalType> canonicals = fhirObject.getDefinitionCanonical();
		if (canonicals.isEmpty()) {
			return;
		}
		String canonical = canonicals.get(0).getValue();
		if (StringUtils.isBlank(canonical)) {
			return;
		}
		String url = canonical;
		int sep = canonical.indexOf('|');
		if (sep >= 0) {
			url = canonical.substring(0, sep);
		}
		String codeSegment = StringUtils.substringAfterLast(url, "/");
		if (StringUtils.isNotBlank(codeSegment) && !codeSegment.equals(billable.getCode())) {
			throw new IFhirTransformerException("ERROR",
					"definitionCanonical " + canonical + " references a different code than ChargeItem.code",
					HTTP_UNPROCESSABLE, List.of("ChargeItem.definitionCanonical"));
		}
		// version validity at the service date (encounter date), via the contributed
		// effectivePeriod of the ChargeItemDefinition
		Period period = getEffectivePeriod(billable);
		if (period != null) {
			LocalDate date = encounter.getDate();
			if (date == null) {
				throw new IFhirTransformerException("ERROR", "Encounter has no date", HTTP_UNPROCESSABLE,
						List.of("ChargeItem.definitionCanonical"));
			}
			if (period.hasStart() && date.isBefore(toLocalDate(period.getStart()))) {
				throw new IFhirTransformerException("ERROR",
						billable.getCode() + " is not yet valid at " + date, HTTP_UNPROCESSABLE,
						List.of("ChargeItem.definitionCanonical"));
			}
			if (period.hasEnd() && date.isAfter(toLocalDate(period.getEnd()))) {
				throw new IFhirTransformerException("ERROR",
						billable.getCode() + " is no longer valid at " + date + " (tariff version expired)",
						HTTP_UNPROCESSABLE, List.of("ChargeItem.definitionCanonical"));
			}
		}
	}

	private double assertQuantity(ChargeItem fhirObject) {
		if (!fhirObject.hasQuantity() || fhirObject.getQuantity().getValue() == null
				|| fhirObject.getQuantity().getValue().doubleValue() <= 0) {
			throw new IFhirTransformerException("ERROR", "Quantity must be a positive number", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.quantity"));
		}
		return fhirObject.getQuantity().getValue().doubleValue();
	}

	private void assertMandator(ChargeItem fhirObject) {
		List<ChargeItemPerformerComponent> performers = fhirObject.getPerformer();
		if (performers.isEmpty() || performers.get(0).getActor() == null
				|| StringUtils.isBlank(performers.get(0).getActor().getReferenceElement().getIdPart())) {
			throw new IFhirTransformerException("ERROR", "Missing performer", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.performer"));
		}
		resolveAndSetMandator(performers.get(0).getActor().getReferenceElement().getIdPart());
	}

	private void assertMandator(ChargeItem fhirObject, IMandator encounterMandator) {
		List<ChargeItemPerformerComponent> performers = fhirObject.getPerformer();
		if (performers.isEmpty() || performers.get(0).getActor() == null
				|| StringUtils.isBlank(performers.get(0).getActor().getReferenceElement().getIdPart())) {
			if (encounterMandator != null) {
				contextService.setActiveMandator(encounterMandator);
				return;
			} else {
				throw new IFhirTransformerException("WARNING", "No performer set or available via encounter", 0);
			}
		}
		resolveAndSetMandator(performers.get(0).getActor().getReferenceElement().getIdPart());
	}

	private void resolveAndSetMandator(String mandatorId) {
		IMandator mandator = coreModelService.load(mandatorId, IMandator.class).orElse(null);
		if (mandator == null) {
			throw new IFhirTransformerException("ERROR", "Unresolvable performer " + mandatorId, HTTP_UNPROCESSABLE,
					List.of("ChargeItem.performer"));
		}
		contextService.setActiveMandator(mandator);
	}

	private IBillable assertBillable(ChargeItem fhirObject) {
		Optional<ICodeElement> iCodeElement = CodeSystemUtil.loadCodeElementEntryInCodeableConcept(codeElementService,
				fhirObject.getCode());
		if (iCodeElement.isEmpty()) {
			throw new IFhirTransformerException("ERROR", "No codeElement found", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.code"));
		}

		ICodeElement _iCodeElement = iCodeElement.get();
		if (!(_iCodeElement instanceof IBillable)) {
			throw new IFhirTransformerException("ERROR", "Non-billable codeElement found", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.code"));
		}
		return (IBillable) _iCodeElement;
	}

	private IEncounter assertEncounter(ChargeItem fhirObject) {
		IIdType referenceElement = fhirObject.getContext().getReferenceElement();
		String encounterId = referenceElement.getIdPart();
		if (StringUtils.isBlank(encounterId)) {
			// currently context is encounter only
			throw new IFhirTransformerException("ERROR", "Missing encounter parameter", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.context"));
		}

		IEncounter encounter = coreModelService.load(encounterId, IEncounter.class).orElse(null);
		if (encounter == null) {
			throw new IFhirTransformerException("ERROR", "Invalid encounter", HTTP_UNPROCESSABLE,
					List.of("ChargeItem.context"));
		}
		return encounter;
	}

	private Period getEffectivePeriod(ICodeElement codeElement) {
		if (contributors == null) {
			return null;
		}
		for (ICodeElementFhirContributor contributor : contributors) {
			if (StringUtils.equalsIgnoreCase(contributor.getCodeSystemName(), codeElement.getCodeSystemName())) {
				ChargeItemDefinition definition = new ChargeItemDefinition();
				contributor.contributeToChargeItemDefinition(definition, codeElement);
				return definition.hasEffectivePeriod() ? definition.getEffectivePeriod() : null;
			}
		}
		return null;
	}

	private String getCanonicalUrl(IBillable billable) {
		if (billable == null) {
			return null;
		}
		Optional<ICodeElementServiceContribution> contribution = codeElementService.getContribution(null,
				billable.getCodeSystemName());
		if (contribution.isPresent()) {
			return ChargeItemDefinitionICodeElementTransformer.CANONICAL_BASE_URL + "/"
					+ contribution.get().getTyp().name().toLowerCase() + "/"
					+ billable.getCodeSystemName().toLowerCase() + "/" + billable.getCode();
		}
		return null;
	}

	private static LocalDate toLocalDate(Date date) {
		return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
	}

	@Override
	public boolean matchesTypes(Class<?> fhirClazz, Class<?> localClazz) {
		return ChargeItem.class.equals(fhirClazz) && IBilled.class.equals(localClazz);
	}

}
