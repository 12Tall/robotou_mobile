package io.github.robotou.ssh;

import java.util.*;

/** Lightweight lexical highlighting. Tokens use the same UTF-16 offsets as Editable. */
enum Syntax {
    PLAIN("", ""),
    SHELL("Shell","if then else elif fi case esac for in do done while until function select export local readonly declare return exit break continue source echo printf cd set unset test exec"),
    PYTHON("Python","and as assert async await break class continue def del elif else except finally for from global if import in is lambda nonlocal not or pass raise return try while with yield match case"),
    JAVA("Java / Kotlin","abstract as break case catch class const continue data default do else enum extends final finally for fun if implements import in instanceof interface is new object override package private protected public record return sealed static super switch synchronized this throw throws try val var void when while boolean byte char double float int long short"),
    JS("JavaScript / TypeScript","as async await break case catch class const continue default delete do else enum export extends finally for from function if import in instanceof interface let new of private public return static switch this throw try type typeof var void while yield"),
    C("C / C++ / C#","auto bool break case catch char class const continue default define do double else enum extern float for if include int long namespace new private protected public return short signed sizeof static struct switch template throw try typedef union unsigned using virtual void while"),
    GO("Go","break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var"),
    RUST("Rust","as async await break const continue crate dyn else enum extern fn for if impl in let loop match mod move mut pub ref return self static struct super trait type unsafe use where while"),
    JSON("JSON",""),
    CONFIG("YAML / INI / TOML",""),
    SQL("SQL","select distinct from where as join on left right inner outer group by order asc desc having limit offset union insert into values update set delete create table drop alter index primary key not and or in like is case when then else end"),
    XML("HTML / XML",""),
    MARKDOWN("Markdown","");

    enum Kind { KEYWORD, STRING, COMMENT, VALUE, KEY }
    record Token(int start,int end,Kind kind) {}

    final String label;
    private final Set<String> keywords;
    Syntax(String label,String words){
        this.label=label;
        keywords=new HashSet<>(Arrays.asList(words.split(" ")));
    }

    static Syntax detect(String path,String text){
        String name=path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
        if(name.startsWith(".env."))return CONFIG;
        Syntax result=switch(name.substring(name.lastIndexOf('.')+1)){
            case "sh","bash","zsh","bashrc","zshrc","profile","bash_profile","ksh" -> SHELL;
            case "py","pyw","pyi" -> PYTHON;
            case "java","kt","kts","gradle" -> JAVA;
            case "js","mjs","cjs","ts","jsx","tsx" -> JS;
            case "c","h","cc","cpp","hpp","cs" -> C;
            case "go" -> GO;
            case "rs" -> RUST;
            case "json","jsonc","jsonl" -> JSON;
            case "yml","yaml","ini","conf","cfg","properties","env","toml","service" -> CONFIG;
            case "sql" -> SQL;
            case "xml","html","htm","xhtml","svg" -> XML;
            case "md","markdown","mdown" -> MARKDOWN;
            default -> PLAIN;
        };
        if(result!=PLAIN||!text.startsWith("#!"))return result;
        String first=text.substring(0,Math.min(256,text.length())).split("\n",2)[0];
        if(first.matches(".*[/ ]python[0-9.]*([ \t].*)?"))return PYTHON;
        if(first.matches(".*[/ ](ba|da|z|k)?sh([ \t].*)?"))return SHELL;
        if(first.matches(".*[/ ]node([ \t].*)?"))return JS;
        return PLAIN;
    }

    private static int lineEnd(String s,int i){
        int end=s.indexOf('\n',i);
        return end<0?s.length():end;
    }
    private static int through(String s,int i,String marker){
        int end=s.indexOf(marker,i);
        return end<0?s.length():end+marker.length();
    }
    private int quoted(String s,int start,char quote){
        if(PYTHON==this&&s.startsWith(quote=='"'?"\"\"\"":"'''",start))
            return through(s,start+3,s.substring(start,start+3));
        int i=start+1;
        while(i<s.length()){
            char c=s.charAt(i);
            if(c=='\n'&&quote!='`'&&this!=SHELL&&this!=SQL)return i;
            i++;
            if(c==quote)break;
            if(c=='\\'&&i<s.length()&&!(this==SHELL&&quote=='\''))i++;
        }
        return i;
    }
    private static boolean word(char c){return Character.isLetterOrDigit(c)||c=='_';}
    private static boolean keyAfter(String s,int i,boolean equals){
        while(i<s.length()&&(s.charAt(i)==' '||s.charAt(i)=='\t'))i++;
        return i<s.length()&&(s.charAt(i)==':'||equals&&s.charAt(i)=='=');
    }

    List<Token> scan(String s){
        List<Token> tokens=new ArrayList<>();
        if(this==PLAIN)return tokens;
        boolean slash=this==JAVA||this==JS||this==C||this==GO||this==RUST||this==JSON;
        boolean tag=false;
        int n=s.length();
        for(int i=0;i<n;){
            if(Thread.currentThread().isInterrupted())break;
            char c=s.charAt(i);
            int start=i++;
            Kind kind=null;
            if(this==MARKDOWN){
                if(c=='#'&&(start==0||s.charAt(start-1)=='\n')){
                    i=lineEnd(s,i);kind=Kind.KEYWORD;
                }else if(c=='`'){
                    String fence=s.startsWith("```",start)?"```":"`";
                    i=through(s,start+fence.length(),fence);kind=Kind.STRING;
                }
            }else if(this==XML&&s.startsWith("<!--",start)){
                i=through(s,i+3,"-->");kind=Kind.COMMENT;
            }else if(this==XML&&c=='<'){
                tag=true;
                if(i<n&&s.charAt(i)=='/')i++;
                while(i<n&&(word(s.charAt(i))||":-".indexOf(s.charAt(i))>=0))i++;
                kind=Kind.KEYWORD;
            }else if(this==XML&&c=='>'){
                tag=false;kind=Kind.KEYWORD;
            }else if(this==XML&&!tag){
                continue;
            }else if(slash&&s.startsWith("//",start)||this==SQL&&s.startsWith("--",start)
                    ||c=='#'&&(this==PYTHON||this==CONFIG||this==SHELL&&(start==0||Character.isWhitespace(s.charAt(start-1))))
                    ||this==CONFIG&&c==';'){
                i=lineEnd(s,i);kind=Kind.COMMENT;
            }else if((slash||this==SQL)&&s.startsWith("/*",start)){
                i=through(s,i+1,"*/");kind=Kind.COMMENT;
            }else if(c=='"'||c=='\''||c=='`'){
                i=quoted(s,start,c);
                kind=(this==JSON||this==CONFIG)&&keyAfter(s,i,this==CONFIG)?Kind.KEY:Kind.STRING;
            }else if(this==SHELL&&c=='$'){
                if(i<n&&s.charAt(i)=='{'){
                    i++;
                    while(i<n&&s.charAt(i)!='}'&&s.charAt(i)!='\n')i++;
                    if(i<n&&s.charAt(i)=='}')i++;
                }else while(i<n&&word(s.charAt(i)))i++;
                kind=Kind.VALUE;
            }else if(Character.isDigit(c)){
                while(i<n&&(word(s.charAt(i))||s.charAt(i)=='.'))i++;
                kind=Kind.VALUE;
            }else if(word(c)){
                while(i<n&&(word(s.charAt(i))||(this==CONFIG||this==XML)&&"-.".indexOf(s.charAt(i))>=0))i++;
                if((this==CONFIG||this==SHELL||this==XML)&&keyAfter(s,i,true))kind=Kind.KEY;
                else if(i-start<=16){
                    String token=s.substring(start,i);
                    if(this==SQL)token=token.toLowerCase(Locale.ROOT);
                    if(keywords.contains(token))kind=Kind.KEYWORD;
                    else if(token.equals("true")||token.equals("false")||token.equals("null")||token.equals("nil")
                            ||token.equals("None")||token.equals("True")||token.equals("False"))kind=Kind.VALUE;
                }
            }
            if(kind!=null)tokens.add(new Token(start,i,kind));
        }
        return tokens;
    }
}
