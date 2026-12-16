#!/bin/bash

# error out if any statements fail
set -e

# upload_to_sourceforge
# uploads the release artifacts of distribution/$tag to SourceForge, returns 1 if a required
# upload fails. Bash ignores "set -e" in a function called as a condition: each command checks
# its own result.
function upload_to_sourceforge() {
  local release_dir=/home/pfs/project/g/ge/geoserver/GeoServer/$tag
  local result=0

  pushd distribution/$tag > /dev/null || return 1
  rsync -ave "ssh " *-bin.zip *-war.zip *doc.zip $SF_USER@$SF_HOST:$release_dir/ || result=1
  # don't fail if exe or pdf is not around
  rsync -ave "ssh " *.exe *.pdf $SF_USER@$SF_HOST:$release_dir/ || true
  rsync -ave "ssh " plugins/*.zip $SF_USER@$SF_HOST:"$release_dir/extensions" || result=1
  popd > /dev/null
  return $result
}

# print_manual_upload_instructions
# tells the release manager how to upload the artifacts to SourceForge by hand. The artifacts
# are on the Jenkins machine, they have to be downloaded from the geoserver-release build first.
function print_manual_upload_instructions() {
  local release_dir=/home/pfs/project/g/ge/geoserver/GeoServer/$tag

  echo
  echo "The upload to SourceForge failed. The other release steps are done: do not run this job again."
  echo "Upload the artifacts by hand from a machine with ssh access to SourceForge:"
  echo "1. Download the artifacts of the geoserver-release build of $tag, with its \"(all files in zip)\" link:"
  echo "   <geoserver-release build URL>/artifact/distribution/$tag/*zip*/$tag.zip"
  echo "2. Unzip the file, and upload its contents from the $tag folder:"
  echo "   rsync -ave ssh *-bin.zip *-war.zip *doc.zip <sf-user>@$SF_HOST:$release_dir/"
  echo "   rsync -ave ssh plugins/*.zip <sf-user>@$SF_HOST:$release_dir/extensions"
  echo "The Windows installer goes to $release_dir/ as well."
  echo "When SourceForge refuses ssh connections, use the upload page of the project files instead."
}

# pom_property <commit> <property>
# prints the value of <property> in the src/pom.xml of <commit>
function pom_property() {
  git show $1:src/pom.xml | grep -m1 "<$2>" | sed "s/ *<$2>\(.*\)<\/$2>.*/\1/"
}

# advance_dependency <gt|gwc> <released version>
# moves GeoTools or GeoWebCache to the SNAPSHOT after the version used by the release. The target
# is computed from the release, not from the branch: a branch already moved ahead stays as it is.
# A release made against a SNAPSHOT or a revision leaves the version unchanged.
function advance_dependency() {
  local dependency=$1
  local released=$2
  if [[ "$released" =~ ^[0-9]+(\.[0-9]+)+$ ]]; then
    build/version.sh $dependency `get_next_version $released`
  fi
}

function usage() {
  echo "$0 [options] <tag> <branch> <user> <email>"
  echo
  echo " tag :    Release tag (eg: 2.1.4, 2.2-beta1, ...)"
  echo " branch:  Release branch (eg, 2.1.x, 2.2.x)"
  echo " user:    Git username (required for GeoServer 3.x)"
  echo " email:   Git email (required for GeoServer 3.x)"
  echo
  echo "Environment variables:"
  echo " MAVEN_SETTINGS : settings.xml override"
  echo " SKIP_DEPLOY : Skips deploy to maven repository"
  echo " SKIP_COMMUNITY : Skips deploy of community modules"
  echo " SKIP_UPLOAD : Skips upload to source forge"
}

if [ -z $2 ]; then
  usage
  exit
fi

tag=$1
branch=$2
git_user=$3
git_email=$4

# load properties + functions
. "$( cd "$( dirname "$0" )" && pwd )"/properties
. "$( cd "$( dirname "$0" )" && pwd )"/functions

if [ `is_version_num $tag` == "0" ]; then
  echo "$tag is a not a valid release tag"
  exit 1
fi
if [ `is_primary_branch_num $tag` == "1" ]; then
  echo "$tag is a not a valid release tag, can't be same as primary branch name"
  exit 1
fi

pushd .. > /dev/null

# Determine major version to select branch-specific behaviour
major_version=$(echo "$tag" | cut -d. -f1)

# fetch single tag
git fetch origin refs/tags/$tag:refs/tags/$tag --no-tags

if [ "$major_version" -ge 3 ]; then
  git fetch origin $tag.x:$tag.x
fi

# ensure tag already exists
if [ `git tag --list $tag | wc -l` == 0 ]; then
  echo "tag $tag not available on $GS_GIT_URL"
  exit 1
fi

if [ "$major_version" -ge 3 ]; then
  # GeoServer 3.x+ uses a temporary release branch $tag.x
  if [ `git branch --list $tag.x | wc -l` == 1 ]; then
    echo "branch $tag.x exists, checking out"
    git checkout $tag.x
  else
    echo "release branch $tag.x not available, run build_release.sh first"
    exit 1
  fi

  # ensure the tagged revision is actually on this branch (ancestry check)
  if ! git merge-base --is-ancestor $tag HEAD; then
     echo "Tag $tag is not an ancestor of branch $tag.x"
     echo "(Perhaps $tag.x is from a prior failed attempt and can be removed)"
     exit 1
  fi
else
  # GeoServer 2.x uses tag directly
  git checkout $tag
fi

# deploy the release to maven repo
pushd src > /dev/null
if [ -z $SKIP_DEPLOY ]; then
   mvn clean install -P release,pending -DskipTests $MAVEN_FLAGS 
   mvn deploy -P release,pending -DskipTests $MAVEN_FLAGS 
else
   echo "Skipping mvn deploy -P release,pending -DskipTests $MAVEN_FLAGS"
fi

if [ -z $SKIP_COMMUNITY ]; then
   pushd community > /dev/null
   set +e
   mvn clean install -P communityRelease -DskipTests $MAVEN_FLAGS || true
   mvn deploy -P communityRelease -DskipTests $MAVEN_FLAGS || true

   set -e
   popd > /dev/null
else
   echo "Skipping mvn clean deploy -P communityRelease -DskipTests $MAVEN_FLAGS"
fi

popd > /dev/null

# upload artifacts to sourceforge
# A failed upload does not stop the job: the Maven artifacts are already deployed, and the
# release branch still has to be reverted and merged back. The failure is reported at the end.
upload_failed=false
if [ -z $SKIP_UPLOAD ]; then
  if ! upload_to_sourceforge; then
    upload_failed=true
  fi
else
  echo "Skipping rsync -ave "ssh " *.zip *.exe $SF_USER@$SF_HOST:/home/pfs/project/g/ge/geoserver/GeoServer/$tag/"
  echo "Skipping rsync -ave "ssh " *.zip $SF_USER@$SF_HOST:"/home/pfs/project/g/ge/geoserver/GeoServer/$tag/extensions""
fi

# GeoServer 3.x+: revert release commit on branch, merge back to development branch
if [ "$major_version" -ge 3 ]; then
  init_git $git_user $git_email

  git revert --no-edit $tag
  git push origin $tag.x

  git fetch origin $branch:$branch
  git checkout $branch
  git merge --no-ff $tag.x -m "Release $tag completed"

  # stable branch advances to next patch SNAPSHOT
  if [[ "$branch" =~ ^[0-9]+\.[0-9]+\.x$ && "$tag" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    old_ver=`get_pom_version src/pom.xml`
    new_ver=`get_next_version $tag`
    echo "updating version numbers from $old_ver to $new_ver-SNAPSHOT"
    update_snapshot_version $new_ver
    advance_dependency gt `pom_property $tag gt.version`
    advance_dependency gwc `pom_property $tag gwc.version`
    git commit -am "Advance $branch to $new_ver-SNAPSHOT"
  fi
  git push origin $branch
fi

if [ "$upload_failed" == true ]; then
  print_manual_upload_instructions
  exit 1
fi

