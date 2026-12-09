package ch.elexis.core.model.billable;

import java.util.Optional;

import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

import ch.elexis.core.model.Identifiable;
import ch.elexis.core.services.IContextService;
import ch.elexis.core.services.IModelService;
import ch.elexis.core.services.IStoreToStringContribution;

/**
 * {@link IStoreToStringContribution} for {@link DiscountBillable}. The store-to-string is
 * {@code <class name>::F<signed amount in cents>}, e.g.
 * {@code ch.elexis.core.model.billable.DiscountBillable::F-1500}. It fits the persistence limits of a billed
 * reference ({@code KLASSE varchar(80)}, {@code LEISTG_CODE varchar(25)}) and is self-describing, so a
 * {@link DiscountBillable} can be recreated from it at any time, e.g. via {@code IBilled#getBillable()}.
 */
@Component
public class DiscountBillableStoreToStringContribution implements IStoreToStringContribution {

	public static final String TYPE = DiscountBillable.class.getName();

	private static IModelService coreModelService;
	private static IContextService contextService;

	@Reference(target = "(" + IModelService.SERVICEMODELNAME + "=ch.elexis.core.model)")
	public void setCoreModelService(IModelService service) {
		coreModelService = service;
	}

	@Reference
	public void setContextService(IContextService service) {
		contextService = service;
	}

	public static IModelService getCoreModelService() {
		return coreModelService;
	}

	public static IContextService getContextService() {
		return contextService;
	}

	@Override
	public Optional<String> storeToString(Identifiable identifiable) {
		if (identifiable instanceof DiscountBillable) {
			return Optional
					.of(TYPE + DOUBLECOLON + DiscountBillable.encodeId(((DiscountBillable) identifiable).getAmountCents()));
		}
		return Optional.empty();
	}

	@Override
	public Optional<Identifiable> loadFromString(String storeToString) {
		if (storeToString != null && storeToString.startsWith(TYPE + DOUBLECOLON)) {
			String id = storeToString.substring(TYPE.length() + DOUBLECOLON.length());
			return DiscountBillable.decodeId(id).map(cents -> (Identifiable) new DiscountBillable(cents));
		}
		return Optional.empty();
	}

	@Override
	public Class<?> getEntityForType(String type) {
		if (TYPE.equals(type)) {
			return DiscountBillable.class;
		}
		return null;
	}

	@Override
	public String getTypeForEntity(Object entityInstance) {
		if (entityInstance instanceof DiscountBillable) {
			return TYPE;
		}
		return null;
	}

	@Override
	public String getTypeForModel(Class<?> interfaze) {
		if (DiscountBillable.class.equals(interfaze)) {
			return TYPE;
		}
		return null;
	}
}
