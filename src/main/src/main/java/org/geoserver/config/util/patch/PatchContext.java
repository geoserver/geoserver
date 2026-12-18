/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.config.util.patch;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.geoserver.ows.util.OwsUtils;
import org.geoserver.ows.util.PropertyCopyPolicy;

/**
 * Context for tracking REST patch operations, allowing to determine if a property was explicitly set to null in the XML
 * or JSON (as XStream turns nulls into empty strings). For a complete picture of the problem see the package-info of
 * org.geoserver.config.util.patch.
 */
public final class PatchContext {

    /**
     * Copy policy to be used during REST patch processing, which copies non-null values and also null values if they
     * were explicitly set to null in the XML/JSON (as opposed to properties that are missing from the XML/JSON and
     * should be ignored).
     */
    private static class PatchCopyPolicy implements PropertyCopyPolicy {
        @Override
        public boolean shouldCopy(String propertyName, Object source, Object target, Object newValue) {
            PatchContext pc = PatchContext.get();
            if (pc == null) return newValue != null;

            if (newValue != null) {
                return true;
            }

            return pc.isExplicitNull(source.getClass(), propertyName);
        }

        @Override
        public Object mapValue(String propertyName, Object source, Object target, Object newValue) {
            PatchContext pc = PatchContext.get();

            if (pc != null && pc.isExplicitNull(source.getClass(), propertyName)) {
                return null;
            }

            return newValue;
        }
    }

    /**
     * Copy policy to be used during REST patch processing, which only copies properties present in the XML/JSON (or
     * explicitly set to null), and merges nested objects of the configured types into the existing ones rather than
     * replacing them. Checking for presence covers primitive properties, which XStream leaves at {@code 0} or
     * {@code false} when missing from the payload.
     */
    private static class PatchMergeCopyPolicy implements PropertyCopyPolicy {

        private final List<Class<?>> mergeTypes;

        PatchMergeCopyPolicy(Class<?>... mergeTypes) {
            this.mergeTypes = List.of(mergeTypes);
        }

        @Override
        public boolean shouldCopy(String propertyName, Object source, Object target, Object newValue) {
            PatchContext pc = PatchContext.get();
            if (pc == null) return newValue != null;
            if (pc.isExplicitNull(source.getClass(), propertyName)) return true;
            return newValue != null && pc.isPresent(source.getClass(), propertyName);
        }

        @Override
        public Object mapValue(String propertyName, Object source, Object target, Object newValue) {
            PatchContext pc = PatchContext.get();
            if (pc != null && pc.isExplicitNull(source.getClass(), propertyName)) {
                return null;
            }
            Class<?> mergeType = getMergeType(newValue);
            Object current = mergeType != null ? OwsUtils.get(target, propertyName) : null;
            if (current == null) {
                return newValue;
            }
            OwsUtils.copy(newValue, current, mergeType, this);
            return current;
        }

        private Class<?> getMergeType(Object value) {
            return mergeTypes.stream()
                    .filter(t -> t.isInstance(value))
                    .findFirst()
                    .orElse(null);
        }
    }

    /**
     * Copy policy for payloads pre-filled from the stored object, which copies like {@link PatchCopyPolicy} and merges
     * nested objects of the configured types like {@link PatchMergeCopyPolicy}.
     */
    private static class PatchCopyMergePolicy extends PatchCopyPolicy {

        private final PatchMergeCopyPolicy merge;

        PatchCopyMergePolicy(Class<?>... mergeTypes) {
            this.merge = new PatchMergeCopyPolicy(mergeTypes);
        }

        @Override
        public Object mapValue(String propertyName, Object source, Object target, Object newValue) {
            return merge.mapValue(propertyName, source, target, newValue);
        }
    }

    public static final PropertyCopyPolicy PATCH_COPY_POLICY = new PatchCopyPolicy();

    private static final ThreadLocal<PatchContext> TL = new ThreadLocal<>();

    /** Checks if the current thread is processing a REST patch operation, i.e. if a PatchContext is active. */
    public static boolean isActive() {
        return TL.get() != null;
    }

    /** Gets the current PatchContext for the thread, or null if not active. Only valid during REST patch processing. */
    public static PatchContext get() {
        return TL.get();
    }

    /**
     * Starts a new PatchContext for the current thread. Should be called at the beginning of REST patch processing, and
     * stop() should be called at the end to clean up the ThreadLocal.
     */
    public static void start() {
        TL.set(new PatchContext());
    }

    /**
     * Stops the current PatchContext for the thread, cleaning up the ThreadLocal. Should be called at the end of REST
     * patch processing.
     */
    public static void stop() {
        TL.remove();
    }

    /**
     * The current serialized path being processed, used to correlate the XML/JSON path with the real member being set
     * in PatchTrackingMapper.
     */
    private String currentSerializedPath;

    /**
     * Mapping of serialized paths to the corresponding member keys (owner class + real member name) being set in
     * PatchTrackingMapper. Used to determine which member is being set when PatchPathTrackingReader detects an explicit
     * null value in the XML/JSON.
     */
    private final Map<String, MemberKey> pathToMember = new HashMap<>();

    /**
     * Set of member keys (owner class + real member name) that were detected as explicitly set to null in the XML/JSON.
     * Used to determine if a property was explicitly set to null when applying the patch.
     */
    private final Set<MemberKey> explicitNullMembers = new HashSet<>();

    /** Set of member keys (owner class + real member name) found in the XML/JSON payload. */
    private final Set<MemberKey> presentMembers = new HashSet<>();

    /**
     * Since PatchTrackingMapper.realMember is called after the value is deserialized, we may detect explicit nulls in
     * the XML/JSON before we know which member they correspond to. In that case we keep track of the serialized paths
     * that were detected as explicit null, and once we resolve the member for that path we can mark it as explicitly
     * null.
     */
    private final Set<String> pendingNullPaths = new HashSet<>();

    /**
     * During a REST PUT operation (with patch semantic) we track if the original value of a property was null or not,
     * so that if the update value is null we can decide whether to ignore it (if the original value was not null) or
     * set it to null (if the original value was explicitly null). This method returns the copy policy to be used,
     * depending on whether we are in a patch context or not.
     */
    public static PropertyCopyPolicy getCopyPolicy() {
        return PatchContext.isActive() ? PatchContext.PATCH_COPY_POLICY : PropertyCopyPolicy.DEFAULT_POLICY;
    }

    /**
     * Returns the copy policy for a REST PUT whose payload was pre-filled from the stored object: copies non-null
     * values, or explicitly set to null, and merges nested objects of the given types property by property.
     *
     * @param mergeTypes the types of nested objects to merge into the existing ones, rather than replace
     * @return the merge policy if a patch context is active, {@link PropertyCopyPolicy#DEFAULT_POLICY} otherwise
     */
    public static PropertyCopyPolicy getCopyPolicy(Class<?>... mergeTypes) {
        return PatchContext.isActive() ? new PatchCopyMergePolicy(mergeTypes) : PropertyCopyPolicy.DEFAULT_POLICY;
    }

    /**
     * Returns the copy policy for a REST PUT that only copies the properties present in the XML/JSON, or explicitly set
     * to null, and merges nested objects of the given types property by property.
     *
     * @param mergeTypes the types of nested objects to merge into the existing ones, rather than replace
     * @return the merge policy if a patch context is active, {@link PropertyCopyPolicy#DEFAULT_POLICY} otherwise
     */
    public static PropertyCopyPolicy getMergePolicy(Class<?>... mergeTypes) {
        return PatchContext.isActive() ? new PatchMergeCopyPolicy(mergeTypes) : PropertyCopyPolicy.DEFAULT_POLICY;
    }

    /**
     * Sets the current serialized path being processed, used to correlate with the real member being set in
     * PatchTrackingMapper.
     */
    public void setCurrentSerializedPath(String path) {
        this.currentSerializedPath = path;
    }

    /**
     * Gets the current serialized path being processed, or null if not set. Used to correlate with the real member
     * being set in PatchTrackingMapper.
     */
    public String getCurrentSerializedPath() {
        return currentSerializedPath;
    }

    /**
     * Registers the real member (owner class + member name) corresponding to the current XML/JSON serialized path being
     * processed.
     */
    public void registerCurrentMember(Class<?> ownerType, String realMember) {
        if (currentSerializedPath == null) return;

        MemberKey key = new MemberKey(ownerType, realMember);
        pathToMember.put(currentSerializedPath, key);
        presentMembers.add(key);

        // resolve pending explicit nulls
        if (pendingNullPaths.remove(currentSerializedPath)) {
            explicitNullMembers.add(key);
        }
    }

    /**
     * Marks the current serialized path being processed as explicitly set to null in the XML/JSON. If the real member
     * corresponding to the current path is already known, it is marked as explicitly null immediately. Otherwise, the
     * path is added to pendingNullPaths and will be resolved once the member is registered.
     */
    public void markCurrentAsExplicitNull() {
        if (currentSerializedPath == null) return;

        MemberKey key = pathToMember.get(currentSerializedPath);
        if (key != null) {
            explicitNullMembers.add(key);
        } else {
            pendingNullPaths.add(currentSerializedPath);
        }
    }

    /**
     * Checks if the given member (owner class + member name) was explicitly set to null in the XML/JSON, based on the
     * information collected during patch processing.
     *
     * @return
     */
    public boolean isExplicitNull(Class<?> ownerType, String property) {
        return explicitNullMembers.contains(memberKey(ownerType, property));
    }

    /**
     * Checks if the given member (owner class + member name) was present in the XML/JSON payload, either with a value
     * or explicitly set to null.
     */
    public boolean isPresent(Class<?> ownerType, String property) {
        return presentMembers.contains(memberKey(ownerType, property));
    }

    private static MemberKey memberKey(Class<?> ownerType, String property) {
        if (property == null || property.isEmpty()) return new MemberKey(ownerType, "");
        if (Character.isUpperCase(property.charAt(0)) && !StringUtils.isAllUpperCase(property)) {
            // OWSUtils uses property names starting with uppercase, normalize it
            property = Character.toLowerCase(property.charAt(0)) + property.substring(1);
        }
        return new MemberKey(ownerType, property);
    }

    /** Simple key class for identifying a member by its owner class and property name */
    private static final class MemberKey {
        private final Class<?> owner;
        private final String property;

        MemberKey(Class<?> owner, String property) {
            this.owner = owner;
            this.property = property;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof MemberKey)) return false;
            MemberKey other = (MemberKey) o;
            return owner == other.owner && Objects.equals(property, other.property);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(owner) * 31 + property.hashCode();
        }
    }
}
