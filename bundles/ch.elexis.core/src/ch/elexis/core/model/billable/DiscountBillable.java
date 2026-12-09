package ch.elexis.core.model.billable;

import java.util.Optional;

import ch.elexis.core.model.IArticle;
import ch.elexis.core.model.IBillable;
import ch.elexis.core.model.IBillableOptifier;
import ch.elexis.core.model.IBillableVerifier;
import ch.elexis.core.model.IBilled;
import ch.elexis.core.model.IXid;
import ch.elexis.core.types.VatInfo;
import ch.rgw.tools.Money;

/**
 * Transient {@link IBillable} representing a discount (Rabatt) on another billed position, typically an
 * {@link IArticle}. The discount is not persisted as a billable of its own, its store-to-string only carries
 * the signed amount in cents (see {@link DiscountBillableStoreToStringContribution}), so an instance can be
 * recreated from a persisted {@link IBilled} via {@link IBilled#getBillable()}.
 * <p>
 * The referenced article is kept in two places: as an in-memory field (valid in the creating session), and
 * persisted as extInfo {@link #EXT_TARGET_ARTICLE_ID} on the {@link IBilled} (see
 * {@link #getTargetArticle(IBilled)}). The last given amount per article is persisted as extInfo
 * {@link #EXT_LAST_AMOUNT_CENTS} on the article and can be used as proposal via {@link #getLastDiscount(IArticle)}.
 * </p>
 */
public class DiscountBillable implements IBillable {

	/** Code system name reported by {@link #getCodeSystemName()}. */
	public static final String CODE_SYSTEM_NAME = "ch.elexis.core.model.billable.DiscountBillable";

	/** ExtInfo key on an {@link IBilled} holding the id of the article the discount applies to. */
	public static final String EXT_TARGET_ARTICLE_ID = "ch.elexis.core.model.billable.discount.targetArticleId";

	/** ExtInfo key on an {@link IArticle} holding the last discount amount in cents given for that article. */
	public static final String EXT_LAST_AMOUNT_CENTS = "ch.elexis.core.model.billable.discount.lastAmountCents";

	private static final char ID_PREFIX = 'F';

	private int amountCents;
	private IArticle article;
	private String text;

	private IBillableOptifier<DiscountBillable> optifier;
	private final IBillableVerifier verifier = new DefaultVerifier();

	/**
	 * @param amountCents the signed discount amount in cents, negative for a discount
	 */
	public DiscountBillable(int amountCents) {
		this.amountCents = amountCents;
	}

	/**
	 * @param article the article this discount applies to
	 * @param amountCents the signed discount amount in cents, negative for a discount
	 */
	public DiscountBillable(IArticle article, int amountCents) {
		this.article = article;
		this.amountCents = amountCents;
	}

	/**
	 * @return the signed discount amount in cents, negative for a discount
	 */
	public int getAmountCents() {
		return amountCents;
	}

	public void setAmountCents(int amountCents) {
		this.amountCents = amountCents;
	}

	/**
	 * @return the article this discount applies to, or <code>null</code> if this instance was recreated from a
	 *         store-to-string (use {@link #getTargetArticle(IBilled)} on the billed instead)
	 */
	public IArticle getArticle() {
		return article;
	}

	public void setArticle(IArticle article) {
		this.article = article;
	}

	/**
	 * Encode the amount as id part of the store-to-string, sign included after the leading {@code F}, e.g.
	 * {@code F-1500} for -15.00.
	 */
	static String encodeId(int amountCents) {
		return ID_PREFIX + Integer.toString(amountCents);
	}

	/**
	 * Decode an id part created by {@link #encodeId(int)}.
	 */
	static Optional<Integer> decodeId(String id) {
		if (id != null && id.length() > 1 && id.charAt(0) == ID_PREFIX) {
			try {
				return Optional.of(Integer.parseInt(id.substring(1)));
			} catch (NumberFormatException e) {
				return Optional.empty();
			}
		}
		return Optional.empty();
	}

	/**
	 * Resolve the article referenced by a billed discount position via its extInfo.
	 *
	 * @param billed a billed created from a {@link DiscountBillable}
	 * @return the referenced article, or empty if none was recorded or it cannot be loaded
	 */
	public static Optional<IArticle> getTargetArticle(IBilled billed) {
		Object articleId = billed.getExtInfo(EXT_TARGET_ARTICLE_ID);
		if (articleId != null && DiscountBillableStoreToStringContribution.getCoreModelService() != null) {
			return DiscountBillableStoreToStringContribution.getCoreModelService()
					.load(articleId.toString(), IArticle.class, true);
		}
		return Optional.empty();
	}

	/**
	 * Get the last discount amount in cents given for the article, e.g. to be used as proposal when billing the
	 * next discount on that article.
	 *
	 * @param article
	 * @return the last given amount in cents, or empty if none was recorded
	 */
	public static Optional<Integer> getLastAmountCents(IArticle article) {
		Object value = article.getExtInfo(EXT_LAST_AMOUNT_CENTS);
		if (value instanceof Number) {
			return Optional.of(((Number) value).intValue());
		}
		if (value instanceof String) {
			try {
				return Optional.of(Integer.parseInt(((String) value).trim()));
			} catch (NumberFormatException e) {
				return Optional.empty();
			}
		}
		return Optional.empty();
	}

	/**
	 * Get a proposal for a new discount on the article, based on the last given amount.
	 *
	 * @param article
	 * @return a new {@link DiscountBillable} referencing the article with the last given amount, or empty if no
	 *         amount was recorded yet
	 */
	public static Optional<DiscountBillable> getLastDiscount(IArticle article) {
		return getLastAmountCents(article).map(cents -> new DiscountBillable(article, cents));
	}

	@Override
	public String getCodeSystemName() {
		return CODE_SYSTEM_NAME;
	}

	@Override
	public String getCode() {
		return "1000";
	}

	@Override
	public String getCodeSystemCode() {
		return "406";
	}

	@Override
	public void setCode(String value) {
		decodeId(value).ifPresent(cents -> this.amountCents = cents);
	}

	@Override
	public String getText() {
		if (text != null) {
			return text;
		}
		return "Rabatt " + new Money(amountCents).getAmountAsString();
	}

	@Override
	public void setText(String value) {
		this.text = value;
	}

	@Override
	public String getId() {
		return getCode();
	}

	@Override
	public String getLabel() {
		return getText();
	}

	@Override
	public VatInfo getVatInfo() {
		return VatInfo.VAT_NONE;
	}

	@Override
	public synchronized IBillableOptifier<DiscountBillable> getOptifier() {
		if (optifier == null) {
			optifier = new DiscountBillableOptifier(DiscountBillableStoreToStringContribution.getCoreModelService(),
					DiscountBillableStoreToStringContribution.getContextService());
		}
		return optifier;
	}

	@Override
	public IBillableVerifier getVerifier() {
		return verifier;
	}

	@Override
	public boolean addXid(String domain, String id, boolean updateIfExists) {
		return false;
	}

	@Override
	public IXid getXid(String domain) {
		return null;
	}

	@Override
	public Long getLastupdate() {
		return Long.valueOf(0);
	}

	@Override
	public String toString() {
		return getLabel();
	}
}
