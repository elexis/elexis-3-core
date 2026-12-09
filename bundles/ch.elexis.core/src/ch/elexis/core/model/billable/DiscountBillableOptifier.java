package ch.elexis.core.model.billable;

import java.util.Optional;

import ch.elexis.core.model.IArticle;
import ch.elexis.core.model.IBilled;
import ch.elexis.core.model.IBillingSystemFactor;
import ch.elexis.core.model.IEncounter;
import ch.elexis.core.services.IContextService;
import ch.elexis.core.services.IModelService;
import ch.rgw.tools.Money;
import ch.rgw.tools.Result;

/**
 * Optifier for {@link DiscountBillable}. The signed amount in cents is set as (negative) points of the billed,
 * so the discount reduces the total of the encounter. Additionally the referenced article is recorded as extInfo
 * on the billed, and the amount as last given amount on the article (see {@link DiscountBillable}).
 */
public class DiscountBillableOptifier extends AbstractOptifier<DiscountBillable> {

	public DiscountBillableOptifier(IModelService coreModelService, IContextService contextService) {
		super(coreModelService, contextService);
	}

	@Override
	public Result<IBilled> add(DiscountBillable billable, IEncounter encounter, double amount, boolean save) {
		Result<IBilled> result = super.add(billable, encounter, amount, save);
		if (result.isOK() && result.get() != null) {
			IBilled billed = result.get();
			IArticle article = billable.getArticle();
			if (article != null) {
				billed.setText("Rabatt: " + article.getLabel());
				billed.setExtInfo(DiscountBillable.EXT_TARGET_ARTICLE_ID, article.getId());
				if (save) {
					coreModelService.save(billed);
				}
				article.setExtInfo(DiscountBillable.EXT_LAST_AMOUNT_CENTS,
						Integer.toString(billable.getAmountCents()));
				coreModelService.save(article);
			}
		}
		return result;
	}

	@Override
	protected void setPrice(DiscountBillable billable, IBilled billed) {
		billed.setFactor(1.0);
		billed.setPoints(billable.getAmountCents());
		billed.setNetPrice(new Money());
	}

	@Override
	public Optional<IBillingSystemFactor> getFactor(IEncounter encounter) {
		return Optional.empty();
	}
}
