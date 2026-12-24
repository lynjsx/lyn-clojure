s/\.lynj/.lynclj/g
s/\.ljava/.lclj/g
s/"lynj"/"lynclj"/g
s/"ljava"/"lclj"/g
s/lynjFile/lyncljFile/g
s/([^A-Za-z/.])lynj([ :-])/\1lynclj\2/g
s/Lyn Java/Lyn Clojure/g
s/lyn-java/lyn-clojure/g
s/LYN_JAVA/LYN_CLOJURE/g
s/AppSetup\.java/setup.clj/g
s/JDK JavaCompiler unavailable/The Clojure compiler is unavailable/g
