package ch.elexis.core.findings.util.fhir.transformer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.r4.model.ChargeItemDefinition;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicyOption;

import ca.uhn.fhir.model.api.Include;
import ca.uhn.fhir.model.primitive.IdDt;
import ca.uhn.fhir.rest.api.SummaryEnum;
import ch.elexis.core.fhir.CodeSystem;
import ch.elexis.core.findings.util.fhir.ICodeElementFhirContributor;
import ch.elexis.core.findings.util.fhir.IFhirTransformer;
import ch.elexis.core.findings.util.fhir.transformer.helper.CodeSystemUtil;
import ch.elexis.core.model.IArticle;
import ch.elexis.core.model.ICodeElement;
import ch.elexis.core.model.Identifiable;
import ch.elexis.core.services.ICodeElementService;
import ch.elexis.core.services.ICodeElementService.CodeElementTyp;
import ch.elexis.core.services.ICodeElementServiceContribution;
import io.quarkus.arc.All;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;

/**
 * Transforms {@link ICodeElement}s of {@link CodeElementTyp#SERVICE} and
 * {@link CodeElementTyp#ARTICLE} to {@link ChargeItemDefinition}s, making the
 * different billable types (e.g. Tardoc services, Artikelstamm articles)
 * available as billing definitions. The FHIR id is the Elexis id of the
 * element, which is not derivable from system and code alone, as it may encode
 * validity date and law (e.g. Tardoc ids like {@code 00.01.0010-20240101-KVG});
 * system and code are carried separately in the {@code code} element.
 * System-specific details are contributed via {@link ICodeElementFhirContributor}.
 * The transformer is read-only, creating or updating local objects is not
 * supported.
 */
@Dependent
@Component(property = IFhirTransformer.TRANSFORMERID + "=ChargeItemDefinition.ICodeElement")
public class ChargeItemDefinitionICodeElementTransformer implements IFhirTransformer<ChargeItemDefinition, ICodeElement> {

	private static final String CANONICAL_BASE_URL = "http://elexis.info/fhir/ChargeItemDefinition";

	@Inject
	@Reference
	private ICodeElementService codeElementService;

	@Inject
	@All
	@Reference(cardinality = ReferenceCardinality.MULTIPLE, policyOption = ReferencePolicyOption.GREEDY)
	private volatile List<ICodeElementFhirContributor> contributors;

	@Override
	public Optional<ChargeItemDefinition> getFhirObject(ICodeElement localObject, SummaryEnum summaryEnum,
			Set<Include> includes) {
		Optional<ICodeElementServiceContribution> contribution = codeElementService.getContribution(null,
				localObject.getCodeSystemName());
		if (contribution.isEmpty()) {
			return Optional.empty();
		}
		CodeElementTyp typ = contribution.get().getTyp();
		if (typ != CodeElementTyp.SERVICE && typ != CodeElementTyp.ARTICLE) {
			return Optional.empty();
		}

		ICodeElementFhirContributor contributor = getContributor(localObject.getCodeSystemName());

		ChargeItemDefinition definition = new ChargeItemDefinition();
		if (localObject instanceof Identifiable) {
			Identifiable identifiable = (Identifiable) localObject;
			definition.setId(new IdDt("ChargeItemDefinition", identifiable.getId()));
			definition.addIdentifier(getElexisObjectIdentifier(identifiable));
		}
		definition.setUrl(CANONICAL_BASE_URL + "/" + typ.name().toLowerCase() + "/"
				+ localObject.getCodeSystemName().toLowerCase() + "/" + localObject.getCode());
		definition.setStatus(PublicationStatus.ACTIVE);
		definition.setTitle(localObject.getText());
		definition.setDescription(localObject.getText());

		CodeableConcept code = new CodeableConcept();
		code.addCoding(CodeSystemUtil.getCodeElementCoding(codeElementService, localObject));
		if (localObject instanceof IArticle) {
			String gtin = ((IArticle) localObject).getGtin();
			if (StringUtils.isNotBlank(gtin)) {
				Coding gtinCoding = CodeSystemUtil.getGtinCoding(gtin);
				if (gtinCoding != null) {
					code.addCoding(gtinCoding);
				}
			}
		}
		definition.setCode(code);

		// single contributor call, adds price (if any) and system-specific fields
		if (contributor != null) {
			contributor.contributeToChargeItemDefinition(definition, localObject);
		}

		return Optional.of(definition);
	}

	@Override
	public Optional<ICodeElement> getLocalObject(ChargeItemDefinition fhirObject) {
		// primary: resolve via the codeElement coding, using the definition as load
		// context source
		for (Coding coding : fhirObject.getCode().getCoding()) {
			if (StringUtils.startsWith(coding.getSystem(), CodeSystem.CODEELEMENT.getUrl())) {
				String typAndSystem = StringUtils.substring(coding.getSystem(),
						CodeSystem.CODEELEMENT.getUrl().length() + 1);
				String[] parts = typAndSystem.split("/");
				if (parts.length == 2 && StringUtils.isNotBlank(coding.getCode())) {
					ICodeElementFhirContributor contributor = getContributor(parts[1]);
					Map<Object, Object> context = codeElementService.createContext();
					if (contributor != null) {
						contributor.contributeToLoadContext(fhirObject, context);
					}
					Optional<ICodeElement> loaded = codeElementService.loadFromString(parts[1], coding.getCode(),
							context);
					if (loaded.isPresent()) {
						return loaded;
					}
				}
			}
		}
		// fallback: resolve via the id
		String id = fhirObject.getIdElement().getIdPart();
		if (StringUtils.isNotBlank(id) && contributors != null) {
			for (ICodeElementFhirContributor contributor : contributors) {
				Optional<ICodeElement> loaded = contributor.loadById(id);
				if (loaded.isPresent()) {
					return loaded;
				}
			}
		}
		return Optional.empty();
	}

	@Override
	public Optional<ICodeElement> updateLocalObject(ChargeItemDefinition fhirObject, ICodeElement localObject) {
		// read-only, code element catalogs are imported, not authored via FHIR
		return Optional.empty();
	}

	@Override
	public Optional<ICodeElement> createLocalObject(ChargeItemDefinition fhirObject) {
		// read-only, code element catalogs are imported, not authored via FHIR
		return Optional.empty();
	}

	@Override
	public boolean matchesTypes(Class<?> fhirClazz, Class<?> localClazz) {
		return ChargeItemDefinition.class.equals(fhirClazz) && ICodeElement.class.equals(localClazz);
	}

	@Override
	public Optional<? extends Identifiable> getLocalObjectForReference(String fhirReference) {
		String idPart = new IdDt(fhirReference).getIdPart();
		if (StringUtils.isNotBlank(idPart) && contributors != null) {
			for (ICodeElementFhirContributor contributor : contributors) {
				Optional<ICodeElement> loaded = contributor.loadById(idPart);
				if (loaded.isPresent() && loaded.get() instanceof Identifiable) {
					return Optional.of((Identifiable) loaded.get());
				}
			}
		}
		return Optional.empty();
	}

	private ICodeElementFhirContributor getContributor(String codeSystemName) {
		if (contributors == null) {
			return null;
		}
		for (ICodeElementFhirContributor contributor : contributors) {
			if (StringUtils.equalsIgnoreCase(contributor.getCodeSystemName(), codeSystemName)) {
				return contributor;
			}
		}
		return null;
	}

}
