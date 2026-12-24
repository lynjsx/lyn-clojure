# Lyn Clojure. `make` is all that a newcomer needs: a JDK (17 or newer) and curl.
CLOJURE_VERSION := 1.12.8
CLOJURE_JAR := clojure-$(CLOJURE_VERSION).jar
SPEC_JAR := spec.alpha-0.5.238.jar
SPECS_JAR := core.specs.alpha-0.4.74.jar
MAVEN := https://repo1.maven.org/maven2/org/clojure
# A folder that has the three jars already may be used instead of the download: make LYNCLJ_JARS=/path/to/jars
LYNCLJ_JARS ?= $(CURDIR)/build/jars
JARS := $(LYNCLJ_JARS)/$(CLOJURE_JAR):$(LYNCLJ_JARS)/$(SPEC_JAR):$(LYNCLJ_JARS)/$(SPECS_JAR)
JAVA := $(if $(JAVA_HOME),$(JAVA_HOME)/bin/java,java)
JAVAC := $(if $(JAVA_HOME),$(JAVA_HOME)/bin/javac,javac)
JAR := $(if $(JAVA_HOME),$(JAVA_HOME)/bin/jar,jar)
JAVA_SOURCES := $(shell find server/java src/java -name '*.java')
CLOJURE_SOURCES := $(shell find src/lyn -name '*.clj')
RESOURCES := $(shell find server/resources src/resources runtime/dist -type f)

# One suite: make test-core. They need Node and jsdom: npm ci
SUITES := $(patsubst tests/%.mjs,%,$(filter-out tests/lib.mjs tests/shapes.mjs,$(wildcard tests/*.mjs)))

.PHONY: all test clean runtime $(SUITES:%=test-%)
all: build/lynclj.jar

build/jars/$(CLOJURE_JAR): URL := $(MAVEN)/clojure/$(CLOJURE_VERSION)/$(CLOJURE_JAR)
build/jars/$(CLOJURE_JAR): SUM := 7fbd2337e34ac57cb501d1b2238ca2544535e2cd62de271d3800f8d2afcfffb7
build/jars/$(SPEC_JAR): URL := $(MAVEN)/spec.alpha/0.5.238/$(SPEC_JAR)
build/jars/$(SPEC_JAR): SUM := 94cd99b6ea639641f37af4860a643b6ed399ee5a8be5d717cff0b663c8d75077
build/jars/$(SPECS_JAR): URL := $(MAVEN)/core.specs.alpha/0.4.74/$(SPECS_JAR)
build/jars/$(SPECS_JAR): SUM := eb73ac08cf49ba840c88ba67beef11336ca554333d9408808d78946e0feb9ddb
build/jars/%.jar:
	mkdir -p build/jars
	curl -fsSL -o $@.part $(URL)
	echo "$(SUM)  $@.part" | shasum -a 256 -c -
	mv $@.part $@

ifeq ($(LYNCLJ_JARS),$(CURDIR)/build/jars)
GOT := build/jars/$(CLOJURE_JAR) build/jars/$(SPEC_JAR) build/jars/$(SPECS_JAR)
endif

build/.java: $(JAVA_SOURCES) | $(GOT)
	mkdir -p build/java
	@$(JAVAC) -J-Xmx700m --release 17 -nowarn -Xlint:none -g -cp "$(JARS)" -d build/java $(JAVA_SOURCES)
	touch $@

# Compiled ahead: that takes most of a second off each start
build/.clojure: build/.java $(CLOJURE_SOURCES)
	mkdir -p build/clojure
	$(JAVA) -Xmx700m -XX:+UseSerialGC -Dclojure.compile.path=build/clojure -cp "build/clojure:src:src/resources:build/java:$(JARS)" \
	  clojure.lang.Compile $$(cd src && find lyn -name '*.clj' | sed 's/\.clj$$//; s,/,.,g; s,_,-,g' | sort)
	touch $@

build/lynclj.jar: build/.java build/.clojure $(RESOURCES)
	mkdir -p build/dist/dev/lyn/runtime/dist
	cp runtime/dist/* build/dist/dev/lyn/runtime/dist/
	$(JAR) cf $@ -C build/java . -C build/clojure . -C server/resources . -C src/resources . -C build/dist .
	echo "$(JARS)" > build/clojure-jars

test: all
	$(MAKE) -j2 $(SUITES:%=test-%)

$(SUITES:%=test-%): test-%: build/lynclj.jar
	node tests/$*.mjs

# After a change in runtime/*.js: the files that pages load
runtime:
	node runtime/build.mjs

clean:
	rm -rf build
