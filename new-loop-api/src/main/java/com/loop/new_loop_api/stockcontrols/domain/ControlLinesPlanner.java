package com.loop.new_loop_api.stockcontrols.domain;

import com.loop.new_loop_api.common.entity.Business;
import com.loop.new_loop_api.products.entity.Product;
import com.loop.new_loop_api.stockcontrols.entity.ControlType;
import com.loop.new_loop_api.stockcontrols.exception.BusinessWithoutProductsException;
import com.loop.new_loop_api.stockcontrols.exception.EmptyCoffeeControlException;
import com.loop.new_loop_api.stockcontrols.exception.InactiveProductException;
import com.loop.new_loop_api.stockcontrols.exception.ProductBusinessMismatchException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Decides the product lines of a control (spec 012): the requested ones, plus a zero line for every other
 * active product of the control's business and for every product already on the control. Lines already on
 * the control are kept even if their product has since become inactive or changed business.
 */
public final class ControlLinesPlanner {

    public enum Mode { CREATE, EDIT, RESUBMIT, CORRECT }

    public record Line(Product product, Integer total, Integer full, Integer exchange, String observations) {

        static Line zero(Product product) {
            return new Line(product, 0, 0, 0, null);
        }
    }

    private ControlLinesPlanner() {
    }

    /** The requested lines that are kept are returned as the same instances, in the requested order. */
    public static List<Line> plan(Mode mode, Business business, ControlType type, List<Line> requested,
                                  List<Product> existingProducts, List<Product> activeOfBusiness) {
        if (mode == Mode.CREATE && activeOfBusiness.isEmpty()) {
            throw new BusinessWithoutProductsException(business);
        }
        var onControl = existingProducts.stream().map(Product::getId).collect(Collectors.toSet());
        var lines = new ArrayList<Line>();
        var covered = new HashSet<UUID>();
        for (var line : requested) {
            var product = line.product();
            if (!onControl.contains(product.getId())) {
                if (product.getBusiness() != business) {
                    if (!isUseful(type, line)) {
                        continue;
                    }
                    throw new ProductBusinessMismatchException(product.getCode());
                }
                if (!product.getActive()) {
                    throw new InactiveProductException(product.getCode());
                }
            }
            lines.add(line);
            covered.add(product.getId());
        }
        addZeroLines(lines, covered, activeOfBusiness);
        addZeroLines(lines, covered, existingProducts);
        if (business == Business.COFFEE && lines.stream().noneMatch(line -> isUseful(type, line))) {
            throw new EmptyCoffeeControlException();
        }
        return lines;
    }

    private static void addZeroLines(List<Line> lines, Set<UUID> covered, List<Product> products) {
        for (var product : products) {
            if (covered.add(product.getId())) {
                lines.add(Line.zero(product));
            }
        }
    }

    private static boolean isUseful(ControlType type, Line line) {
        return UsefulLine.isUseful(type, line.total(), line.full(), line.exchange());
    }
}
