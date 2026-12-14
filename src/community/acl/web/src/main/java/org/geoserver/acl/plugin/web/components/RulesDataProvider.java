/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.acl.plugin.web.components;

import com.google.common.base.Objects;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.wicket.model.IModel;
import org.geoserver.acl.domain.listing.Listing;
import org.geoserver.acl.domain.listing.Tokens;
import org.geoserver.web.wicket.GeoServerDataProvider;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;

/**
 * Gives a rule table one page of rules at a time, read from the ACL service.
 *
 * <p>A request reads the page to show, the number of rules matching the search box and the number of rules. The
 * provider keeps these answers until {@link #detach()}, called by Wicket at the end of the request. It keeps no rule
 * between requests, because Wicket serializes the provider into the session with its page.
 *
 * <p>The rows follow the priority order of the rules. The service answers the search box: see {@link Listing}.
 */
@SuppressWarnings("serial")
public abstract class RulesDataProvider<R> extends GeoServerDataProvider<R> {

    private static final Pattern QUOTED_KEYWORD = Pattern.compile("^([\"'])(?<keyword>.+)\\1$");

    private static final long NOT_IN_PAGE = -1;

    private final Class<R> modelClass;

    private @Nullable IModel<Set<String>> shownRuleIds;

    // The page read last. A click on an arrow arrives in a later request and looks for its rule in this page.
    private long pageOffset;
    private long pageSize;

    // Answers of the service to the current request
    private transient @Nullable List<R> page;
    private transient @Nullable Integer matches;
    private transient @Nullable Integer total;
    private transient @Nullable List<R> rulesReadById;
    private transient @Nullable Set<String> readRuleIds;

    protected RulesDataProvider(Class<R> modelClass) {
        this.modelClass = modelClass;
    }

    public Class<R> getModelClass() {
        return modelClass;
    }

    @Override
    public Iterator<R> iterator(long first, long count) {
        if (showsRulesById()) {
            return slice(rulesById(), first, count).iterator();
        }
        return page(first, count).iterator();
    }

    /** The number of rows over all the pages. */
    @Override
    public long size() {
        if (showsRulesById()) {
            return rulesById().size();
        }
        List<String> tokens = tokens();
        if (tokens.isEmpty()) {
            return total();
        }
        return matches(tokens);
    }

    /** The number of rows without a search. */
    @Override
    public int fullSize() {
        if (showsRulesById()) {
            return rulesById().size();
        }
        return total();
    }

    /** The rows without search or paging. The table panel asks for them when it is not pageable. */
    @Override
    public List<R> getItems() {
        if (showsRulesById()) {
            return rulesById();
        }
        return list(Listing.all());
    }

    private List<R> page(long first, long count) {
        if (page == null || first != pageOffset || count != pageSize) {
            pageOffset = first;
            pageSize = count;
            page = list(new Listing(tokens(), first, (int) count));
        }
        return page;
    }

    private static <T> List<T> slice(List<T> rules, long first, long count) {
        int from = (int) Math.min(first, rules.size());
        int to = (int) Math.min(first + count, rules.size());
        return rules.subList(from, to);
    }

    private int total() {
        if (total == null) {
            total = countAll();
        }
        return total;
    }

    private int matches(List<String> tokens) {
        if (matches == null) {
            matches = countMatches(tokens);
        }
        return matches;
    }

    @Override
    public void setKeywords(String[] keywords) {
        super.setKeywords(keywords);
        forget();
    }

    /**
     * The search tokens of the keywords of the search box.
     *
     * <p>The table panel splits the search text on spaces. The keywords are joined and split again with the rule of the
     * listing. The listing rejects a blank token and a token holding a Unicode space. The panel gives a blank keyword
     * for a text starting with a space, and leaves a Unicode space inside a keyword.
     */
    private List<String> tokens() {
        String[] keywords = getKeywords();
        if (keywords == null) {
            return List.of();
        }
        Stream<String> unquoted = Arrays.stream(keywords).map(RulesDataProvider::withoutQuotes);
        String searchText = unquoted.collect(Collectors.joining(" "));
        return Tokens.split(searchText);
    }

    // GeoServer reads a keyword in matching quotes as a whole-word search. The listing has no such search, and
    // would look for the quotes in the rules.
    private static String withoutQuotes(String keyword) {
        Matcher quoted = QUOTED_KEYWORD.matcher(keyword);
        if (quoted.matches()) {
            return quoted.group("keyword");
        }
        return keyword;
    }

    /**
     * Limits the table to the rules of some ids, in place of the list of all the rules.
     *
     * @param ruleIds gives the ids of the rules to show at each render, or {@code null} to list all the rules
     */
    public void setShownRuleIds(@Nullable IModel<Set<String>> ruleIds) {
        this.shownRuleIds = ruleIds;
        forget();
    }

    private boolean showsRulesById() {
        return shownRuleIds != null;
    }

    private List<R> rulesById() {
        Set<String> ids = shownRuleIds.getObject();
        if (rulesReadById == null || !ids.equals(readRuleIds)) {
            readRuleIds = Set.copyOf(ids);
            rulesReadById = findInPriorityOrder(ids);
        }
        return rulesReadById;
    }

    // An id without a rule is skipped: someone deleted the rule meanwhile
    private List<R> findInPriorityOrder(Set<String> ids) {
        Stream<R> found = ids.stream().map(this::find).flatMap(Optional::stream);
        Stream<R> ordered = found.sorted(Comparator.comparingLong(this::getPriority));
        return ordered.collect(Collectors.toList());
    }

    @Override
    public void detach() {
        super.detach();
        forget();
    }

    private void forget() {
        page = null;
        matches = null;
        total = null;
        rulesReadById = null;
        readRuleIds = null;
    }

    public void remove(Collection<R> selected) {
        for (R rule : selected) {
            delete(rule);
        }
        forget();
    }

    public void save(R rule) throws DuplicateKeyException {
        update(rule);
        forget();
    }

    public void onDrop(R movedRule, R targetRule) {
        if (Objects.equal(getId(movedRule), getId(targetRule))) {
            return;
        }
        final long pmoved = getPriority(movedRule);
        long ptarget = getPriority(targetRule);
        if (pmoved < ptarget) {
            setPriority(movedRule, ptarget + 1);
        } else {
            setPriority(movedRule, ptarget);
        }
        save(movedRule);
    }

    public boolean canUp(R rule) {
        return listsAllRules() && positionOf(rule) > 0;
    }

    public boolean canDown(R rule) {
        if (!listsAllRules()) {
            return false;
        }
        long position = positionOf(rule);
        return position != NOT_IN_PAGE && position < size() - 1;
    }

    public void moveUp(R rule) {
        move(rule, -1);
    }

    public void moveDown(R rule) {
        move(rule, 1);
    }

    private void move(R rule, int rows) {
        if (!listsAllRules()) {
            return;
        }
        long position = positionOf(rule);
        if (position == NOT_IN_PAGE) {
            return;
        }
        Optional<R> neighbour = ruleAt(position + rows);
        if (neighbour.isPresent()) {
            swap(rule, neighbour.get());
            forget();
        }
    }

    // An arrow swaps a rule with its neighbour in the list of all the rules. A search, or a choice of rules by id,
    // shows rows without their neighbours.
    private boolean listsAllRules() {
        return !showsRulesById() && tokens().isEmpty();
    }

    /**
     * The position of a rule in the list of all the rules, found in the page read last.
     *
     * @return the position, or {@link #NOT_IN_PAGE} if the page does not hold the rule, for instance because someone
     *     deleted it meanwhile
     */
    private long positionOf(R rule) {
        List<R> rules = pageReadLast();
        String id = getId(rule);
        for (int index = 0; index < rules.size(); index++) {
            if (Objects.equal(id, getId(rules.get(index)))) {
                return pageOffset + index;
            }
        }
        return NOT_IN_PAGE;
    }

    /** The rule at a position of the list of all the rules: a row of the page read last, or a rule next to it. */
    private Optional<R> ruleAt(long position) {
        if (position < 0) {
            return Optional.empty();
        }
        List<R> rules = pageReadLast();
        long index = position - pageOffset;
        if (index >= 0 && index < rules.size()) {
            return Optional.of(rules.get((int) index));
        }
        List<R> single = list(new Listing(List.of(), position, 1));
        return single.stream().findFirst();
    }

    private List<R> pageReadLast() {
        return page(pageOffset, pageSize);
    }

    @Override
    public abstract List<Property<R>> getProperties();

    /** Reads the rules of a listing from the service, in priority order. */
    protected abstract List<R> list(Listing listing);

    /** The number of rules matching one of the search tokens. */
    protected abstract int countMatches(List<String> tokens);

    protected abstract int countAll();

    protected abstract Optional<R> find(String id);

    protected abstract R update(R rule) throws DuplicateKeyException;

    protected abstract void delete(R rule);

    protected abstract void swap(R rule, R otherRule);

    protected abstract String getId(R movedRule);

    protected abstract long getPriority(R movedRule);

    protected abstract void setPriority(R movedRule, long l);
}
