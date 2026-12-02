#!/bin/bash

# error out if any statements fail
set -e

function usage() {
  echo "$0 [info]"
  echo "$0 advance [<release> [<gt.release> <gwc.release>]]"
  echo "$0 rename <release> <gt.release> <gwc.release>"
  echo "$0 gt <gt.release>"
  echo "$0 gwc <gwc.release>"
  echo
  echo "Updates version references in the git checkout of the current directory,"
  echo "current versions are read from src/pom.xml."
  echo
  echo " info    : List GeoServer, GeoTools and GeoWebCache versions (default)"
  echo " advance : Stable branch to next patch version, including x.y GeoTools and x.y.z GeoWebCache"
  echo " rename  : Main branch to next series, including GeoTools, GeoWebCache and doc/version.py"
  echo " gt      : GeoTools version only"
  echo " gwc     : GeoWebCache version only"
  echo
  echo "Examples:"
  echo " $0 advance           (3.1.0 -> 3.1.1, GeoTools 36.0 -> 36.1, GeoWebCache 2.1.0 -> 2.1.1)"
  echo " $0 advance 2.28.8    (2.28 -> 2.28.8)"
  echo " $0 advance 3.1.2 36.2 2.1.1"
  echo " $0 rename 3.2.0 37.0 2.2.0"
  echo " $0 gt 36.2"
  echo " $0 gwc 2.1.1"
}

command=${1:-info}

case "$command:$#" in
  info:0|info:1|advance:1|advance:2|advance:4|rename:4|gt:2|gwc:2) ;;
  *) usage; exit 1 ;;
esac

. "$( cd "$( dirname "$0" )" && pwd )"/functions

cd `git rev-parse --show-toplevel`

# get_property <property>
# prints the value of <property> in src/pom.xml
function get_property() {
  grep -m1 "<$1>" src/pom.xml | sed "s/ *<$1>\(.*\)<\/$1>.*/\1/"
}

if [ "$command" == "info" ]; then
  echo "geoserver: `get_pom_version src/pom.xml`"
  echo "geotools: `get_property gt.version`"
  echo "geowebcache: `get_property gwc.version`"
  exit 0
fi

current=`get_pom_version src/pom.xml`
current=${current%-SNAPSHOT}
gt_current=`get_property gt.version`
gt_current=${gt_current%-SNAPSHOT}
gwc_current=`get_property gwc.version`
gwc_current=${gwc_current%-SNAPSHOT}

# set_snapshot_property <property> <release>
# sets <property> in src/pom.xml to <release>-SNAPSHOT
function set_snapshot_property() {
  sed_i "s/\(<$1>\).*\(<\/$1>\)/\1$2-SNAPSHOT\2/" src/pom.xml
}

case "$1" in
  advance)
    release=$2
    gt_release=$3
    gwc_release=$4
    if [ -z $release ]; then
      if [[ ! "$current" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "Current version $current is not x.y.z, specify the release"
        exit 1
      fi
      release=`get_next_version $current`
    fi
    if [ -z $gt_release ] && [[ "$gt_current" =~ ^[0-9]+\.[0-9]+$ ]]; then
      gt_release=`get_next_version $gt_current`
    fi
    if [ -z $gwc_release ] && [[ "$gwc_current" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
      gwc_release=`get_next_version $gwc_current`
    fi
    ;;
  rename)
    release=$2
    gt_release=$3
    gwc_release=$4
    update_version "default='$current'" "default='$release'" doc/version.py
    update_version "default='${current%.*}'" "default='${release%.*}'" doc/version.py
    ;;
  gt)
    gt_release=$2
    ;;
  gwc)
    gwc_release=$2
    ;;
esac

if [ ! -z $release ]; then
  echo "updating $current-SNAPSHOT to $release-SNAPSHOT"
  update_snapshot_version $release
fi
if [ ! -z $gt_release ]; then
  echo "updating GeoTools $gt_current-SNAPSHOT to $gt_release-SNAPSHOT"
  set_snapshot_property gt.version $gt_release
fi
if [ ! -z $gwc_release ]; then
  echo "updating GeoWebCache $gwc_current-SNAPSHOT to $gwc_release-SNAPSHOT"
  set_snapshot_property gwc.version $gwc_release
fi
