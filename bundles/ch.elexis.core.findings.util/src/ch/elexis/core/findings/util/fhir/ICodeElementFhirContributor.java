package ch.elexis.core.findings.util.fhir;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import org.hl7.fhir.r4.model.ChargeItemDefinition;
import org.hl7.fhir.r4.model.ChargeItemDefinition.ChargeItemDefinitionPriceComponentType;
import org.hl7.fhir.r4.model.ChargeItemDefinition.ChargeItemDefinitionPropertyGroupComponent;
import org.hl7.fhir.r4.model.ChargeItemDefinition.ChargeItemDefinitionPropertyGroupPriceComponentComponent;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.StringType;

import ch.elexis.core.model.ICodeElement;
import ch.elexis.core.services.ICodeElementService.CodeElementTyp;
import ch.elexis.core.services.ICodeElementService.ContextKeys;
import ch.elexis.core.services.ICodeElementServiceContribution;
import ch.rgw.tools.Money;

/**
 * SPI for {@link ICodeElementServiceContribution}s that allows a code element
 * system (identified by {@link #getCodeSystemName()}) to contribute
 * system-specific details to the FHIR representation of its
 * {@link ICodeElement}s (e.g. a {@link ChargeItemDefinition} for
 * {@link CodeElementTyp#SERVICE} and {@link CodeElementTyp#ARTICLE} elements).
 * <p>
 * Implementations are registered as OSGi services and are picked up by
 * {@link IFhirTransformer} implementations working on {@link ICodeElement}s.
 * All methods have empty defaults, implementations only override what applies
 * to their code element system.
 * </p>
 */
public interface ICodeElementFhirContributor {

	/**
	 * Extension url used to carry the billing law (e.g. KVG, UVG, IV) of a
	 * {@link ChargeItemDefinition}.
	 */
	String EXTENSION_LAW_URL = "www.elexis.info/extensions/chargeitemdefinition/law";

	/**
	 * Extension url prefix used to carry additional system-specific properties of a
	 * {@link ChargeItemDefinition}, the property key is appended after a slash.
	 */
	String EXTENSION_PROPERTY_URL = "www.elexis.info/extensions/chargeitemdefinition/property";

	/**
	 * The code system name as returned by
	 * {@link ICodeElementServiceContribution#getSystem()} and
	 * {@link ICodeElement#getCodeSystemName()}.
	 *
	 * @return
	 */
	String getCodeSystemName();

	/**
	 * Contribute system-specific fields to the {@link ChargeItemDefinition}, e.g.
	 * {@code effectivePeriod}, {@link #EXTENSION_LAW_URL}, derived-from references
	 * to a parent element, property groups or additional extensions. Called after
	 * the common fields (id, url, code) have been set by the transformer.
	 *
	 * @param definition the definition being built
	 * @param element    the local code element
	 */
	void contributeToChargeItemDefinition(ChargeItemDefinition definition, ICodeElement element);

	/**
	 * Add a base price component (type {@code BASE}, currency CHF) to the
	 * definition.
	 *
	 * @param definition
	 * @param price
	 */
	static void addBasePriceComponent(ChargeItemDefinition definition, Money price) {
		ChargeItemDefinitionPropertyGroupComponent propertyGroup = definition.addPropertyGroup();
		ChargeItemDefinitionPropertyGroupPriceComponentComponent priceComponent = propertyGroup.addPriceComponent();
		priceComponent.setType(ChargeItemDefinitionPriceComponentType.BASE);
		org.hl7.fhir.r4.model.Money amount = new org.hl7.fhir.r4.model.Money();
		amount.setValue(BigDecimal.valueOf(price.getAmount()));
		amount.setCurrency("CHF");
		priceComponent.setAmount(amount);
	}

	/**
	 * Load an {@link ICodeElement} by its Elexis id, as used as the id of the FHIR
	 * representation. The id is not derivable from system and code alone, as it may
	 * encode validity date and law (e.g. Tardoc ids like
	 * {@code 00.01.0010-20240101-KVG}).
	 *
	 * @param id
	 * @return
	 */
	default Optional<ICodeElement> loadById(String id) {
		return Optional.empty();
	}

	/**
	 * Contribute to the context used when loading an {@link ICodeElement} from a
	 * {@link ChargeItemDefinition}. The default implementation maps the
	 * {@code effectivePeriod} start to {@link ContextKeys#DATE} and the
	 * {@link #EXTENSION_LAW_URL} extension to {@link ContextKeys#LAW}.
	 *
	 * @param definition the FHIR representation
	 * @param context    the load context, created via
	 *                   {@link ch.elexis.core.services.ICodeElementService#createContext()}
	 */
	default void contributeToLoadContext(ChargeItemDefinition definition, Map<Object, Object> context) {
		if (definition.hasEffectivePeriod() && definition.getEffectivePeriod().hasStart()) {
			context.put(ContextKeys.DATE, toLocalDate(definition.getEffectivePeriod().getStart()));
		}
		for (Extension extension : definition.getExtension()) {
			if (EXTENSION_LAW_URL.equals(extension.getUrl()) && extension.getValue() instanceof StringType) {
				context.put(ContextKeys.LAW, ((StringType) extension.getValue()).getValue());
			}
		}
	}

	private static LocalDate toLocalDate(Date date) {
		return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
	}
}
