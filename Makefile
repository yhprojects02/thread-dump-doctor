.PHONY: build test run clean

build:
	mkdir -p build/classes
	javac -d build/classes src/com/yhprojects/threaddump/*.java

test: build
	mkdir -p build/test-classes
	javac -cp build/classes -d build/test-classes tests/com/yhprojects/threaddump/AnalyzerTest.java
	java -cp build/classes:build/test-classes com.yhprojects.threaddump.AnalyzerTest

run: build
	PORT=8080 WEB_DIR=web java -cp build/classes com.yhprojects.threaddump.Main

clean:
	rm -rf build
