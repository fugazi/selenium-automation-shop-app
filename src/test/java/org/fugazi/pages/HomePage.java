package org.fugazi.pages;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.qameta.allure.Step;

import org.fugazi.pages.components.FooterComponent;
import org.fugazi.pages.components.HeaderComponent;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

/**
 * Page Object representing the Home Page of the Music Tech Shop.
 */
public class HomePage extends BasePage {

    // Components
    private final HeaderComponent header;
    private final FooterComponent footer;

    // Locators
    private static final By HERO_SECTION = By.cssSelector("section.relative.overflow-hidden");
    private static final By FEATURED_PRODUCTS = By.cssSelector("[data-testid^='product-card-']");
    private static final By MAIN_CONTENT = By.cssSelector("main.flex-1");
    private static final By FEATURED_SECTION = By.xpath("//h2[contains(text(),'Featured Products')]/ancestor::section");
    private static final By PRODUCT_IMAGE_LINK = By.cssSelector("[data-testid^='product-image-link-']");
    private static final By PRODUCT_TITLE_LINK = By.cssSelector("[data-testid^='product-title-link-']");
    private static final By PRODUCT_TITLE_TEXT = By.cssSelector("[data-testid^='product-title-link-'] h3, h3");

    public HomePage(WebDriver driver) {
        super(driver);
        this.header = new HeaderComponent(driver);
        this.footer = new FooterComponent(driver);
    }

    /**
     * Get the header component.
     *
     * @return HeaderComponent instance
     */
    public HeaderComponent header() {
        return header;
    }

    /**
     * Get the footer component.
     *
     * @return FooterComponent instance
     */
    public FooterComponent footer() {
        return footer;
    }

    @Override
    @Step("Verify home page is loaded")
    public boolean isPageLoaded() {
        log.debug("Checking if home page is loaded");
        waitForPageLoad();
        // Home page is loaded if main content is present and hero section or featured products are visible
        return isDisplayed(MAIN_CONTENT) && (isDisplayed(HERO_SECTION) || isDisplayed(FEATURED_SECTION));
    }

    /**
     * Get the list of featured product elements.
     * Note: Products may be animated, so scroll to section first.
     *
     * @return list of product WebElements
     */
    @Step("Get featured products")
    public List<WebElement> getFeaturedProducts() {
        log.debug("Getting featured products");

        // First scroll to featured section to trigger animations
        if (isElementPresent(FEATURED_SECTION)) {
            scrollToElement(FEATURED_SECTION);
            // Wait for animations to complete instead of Thread.sleep
            waitForAnimationsToComplete();
        }

        // Wait for products to be visible with increased timeout
        try {
            waitForVisibility(FEATURED_PRODUCTS);
        } catch (Exception e) {
            log.warn("Featured products not immediately visible, trying to scroll more");
            scrollToBottom();
            // Wait for any elements to appear
            waitForMinimumElements(FEATURED_PRODUCTS, 1);
        }

        return getElements(FEATURED_PRODUCTS);
    }

    /**
     * Get the count of featured products.
     * Note: Products may be animated, so scroll to section first.
     *
     * @return number of featured products
     */
    @Step("Get featured products count")
    public int getFeaturedProductsCount() {
        var count = getPurchasableFeaturedProducts().size();
        log.info("Found {} purchasable featured products", count);
        return count;
    }

    /**
     * Get product names from featured products.
     *
     * @return list of product names
     */
    @Step("Get product names")
    public List<String> getProductNames() {
        var products = getFeaturedProducts();
        return products.stream().map(this::getProductNameFromElement).filter(name -> !name.isEmpty()).toList();
    }

    private String getProductNameFromElement(WebElement productElement) {
        try {
            // Try finding the h3 inside the product title link
            var titleElement = productElement.findElement(PRODUCT_TITLE_TEXT);
            return titleElement.getText().trim();
        } catch (Exception e) {
            log.debug("Could not find title for product: {}", e.getMessage());
            return "";
        }
    }

    /**
     * Click on the first product to navigate to product detail page.
     */
    @Step("Click on first product")
    public void clickFirstProduct() {
        log.info("Clicking on first product");
        clickPurchasableProduct(0);
    }

    /**
     * Click on the featured product at the given index (0-based) of the purchasable products.
     * Products whose add-to-cart button is disabled (out of stock) are skipped, because
     * tests that click a product expect it to be buyable. If every product is out of stock,
     * falls back to the raw featured list so callers can still assert the disabled state.
     *
     * @param index index among in-stock featured products
     */
    @Step("Click on product at index: {index}")
    public void clickProductByIndex(int index) {
        log.info("Clicking on product at index: {}", index);
        clickPurchasableProduct(index);
    }

    private void clickPurchasableProduct(int index) {
        if (index < 0) {
            throw new IndexOutOfBoundsException("Product index " + index + " is out of bounds");
        }
        var products = getFeaturedProducts();
        if (products.isEmpty()) {
            log.warn("No featured products found to click");
            return;
        }

        var candidates = getPurchasableFeaturedProducts();
        if (candidates.size() > index) {
            clickProductElement(candidates.get(index));
            return;
        }

        // Fallback: all featured products may be out of stock — click the raw list item
        log.warn("Only {} purchasable products found; falling back to raw featured list at index {}",
                candidates.size(), index);
        if (index >= products.size()) {
            throw new IndexOutOfBoundsException(
                    "Product index " + index + " is out of bounds. Total products: " + products.size());
        }
        clickProductElement(products.get(index));
    }

    private void clickProductElement(WebElement product) {
        var currentUrl = getCurrentUrl();
        scrollToElement(FEATURED_PRODUCTS);
        // Try multiple approaches to click
        try {
            var imageLink = product.findElement(PRODUCT_IMAGE_LINK);
            executeScript("arguments[0].click();", imageLink);
        } catch (Exception e1) {
            try {
                var titleLink = product.findElement(PRODUCT_TITLE_LINK);
                executeScript("arguments[0].click();", titleLink);
            } catch (Exception e2) {
                executeScript("arguments[0].click();", product);
            }
        }
        waitForPageLoad();
        waitForUrlChange(currentUrl);
    }

    /**
     * Get the featured products that are purchasable (add-to-cart button enabled on detail page).
     * Falls back to the full featured list when none is purchasable.
     */
    @Step("Get purchasable featured products")
    public List<WebElement> getPurchasableFeaturedProducts() {
        var all = getFeaturedProducts();
        if (all.isEmpty()) {
            return all;
        }
        var purchasable = all.stream()
                .filter(this::isProductPurchasable)
                .toList();
        if (purchasable.isEmpty()) {
            log.warn("All {} featured products appear out of stock — falling back to full list", all.size());
            return all;
        }
        return purchasable;
    }

    private boolean isProductPurchasable(WebElement product) {
        var productId = getProductId(product);
        return productId == null || !getOutOfStockProductIds().contains(productId);
    }

    private static String getProductId(WebElement product) {
        var testId = product.getAttribute("data-testid");
        if (testId != null && testId.startsWith("product-card-")) {
            return testId.substring("product-card-".length());
        }
        return null;
    }

    private Set<String> cachedOutOfStockIds;

    /**
     * Fetch the out-of-stock product ids from the site's own product API (same-origin fetch).
     * Falls back to an empty set if the API is unavailable, so the caller keeps the raw list.
     */
    private Set<String> getOutOfStockProductIds() {
        if (cachedOutOfStockIds != null) {
            return cachedOutOfStockIds;
        }
        try {
            var js = (JavascriptExecutor) driver;
            var script = """
                    var done = arguments[arguments.length - 1];
                    fetch('/api/products').then(function(r) { return r.json(); })
                      .then(function(d) {
                        var list = Array.isArray(d) ? d : (d.products || d.data || []);
                        var ids = list.filter(function(p) { return Number(p.stock) === 0; })
                                      .map(function(p) { return String(p.id); });
                        done(JSON.stringify(ids));
                      })
                      .catch(function() { done('[]'); });
                    """;
            driver.manage().timeouts().scriptTimeout(Duration.ofSeconds(10));
            var result = js.executeAsyncScript(script);
            var parsed = new HashSet<String>();
            if (result instanceof String str && !str.isBlank()) {
                try {
                    var ids = new ObjectMapper().readValue(str, new TypeReference<List<String>>() {});
                    parsed.addAll(ids);
                } catch (Exception ex) {
                    log.debug("Could not parse out-of-stock ids: {}", str);
                }
            }
            cachedOutOfStockIds = parsed;
            log.debug("Out-of-stock product ids from API: {}", cachedOutOfStockIds);
            return cachedOutOfStockIds;
        } catch (Exception e) {
            log.debug("Could not fetch product stock from API: {}", e.getMessage());
            cachedOutOfStockIds = Set.of();
            return cachedOutOfStockIds;
        }
    }

    /**
     * Search for a product using the header search.
     *
     * @param searchTerm the term to search for
     */
    @Step("Search for: {searchTerm}")
    public void searchProduct(String searchTerm) {
        header.searchProduct(searchTerm);
    }

    /**
     * Get current cart item count from header.
     *
     * @return cart item count
     */
    public int getCartItemCount() {
        return header.getCartItemCount();
    }
}
