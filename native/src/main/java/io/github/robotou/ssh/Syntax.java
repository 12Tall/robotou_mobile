package io.github.robotou.ssh;

import java.util.*;

/** Lightweight lexical highlighting. Tokens use the same UTF-16 offsets as Editable. */
enum Syntax {
    PLAIN("", ""),
    SHELL("Shell","if then else elif fi case esac for in do done while until function select export local readonly declare return exit break continue source echo printf cd set unset test exec"),
    PYTHON("Python","and as assert async await break class continue def del elif else except finally for from global if import in is lambda nonlocal not or pass raise return try while with yield match case",
            "int float str bool list set tuple dict bytes"),
    JAVA("Java / Kotlin","abstract as break case catch class const continue data default do else enum extends final finally for fun if implements import in instanceof interface is new object override package private protected public record return sealed static super switch synchronized this throw throws try val var when while",
            "void boolean byte char double float int long short"),
    JS("JavaScript / TypeScript","as async await break case catch class const continue default delete do else enum export extends finally for from function if import in instanceof interface let new of private public return static switch this throw try type typeof var void while yield",
            "string number boolean bigint unknown never any"),
    C("C / C++ / C#","auto break case catch class const continue default define do else enum extern for if include namespace new private protected public return sizeof static struct switch template throw try typedef union using virtual while",
            "void bool char double float int long short unsigned signed"),
    GO("Go","break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var",
            "bool byte rune string int int8 int16 int32 int64 uint uint8 uint16 uint32 uint64 float32 float64 error"),
    RUST("Rust","as async await break const continue crate dyn else enum extern fn for if impl in let loop match mod move mut pub ref return self static struct super trait type unsafe use where while",
            "bool char str i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f32 f64"),
    JSON("JSON",""),
    CONFIG("YAML / INI / TOML",""),
    SQL("SQL","select distinct from where as join on left right inner outer group by order asc desc having limit offset union insert into values update set delete create table drop alter index primary key not and or in like is case when then else end"),
    XML("HTML / XML",""),
    MARKDOWN("Markdown","");

    enum Kind { KEYWORD, FUNCTION, TYPE, VARIABLE, KEY, STRING, NUMBER, LITERAL, OPERATOR, COMMENT }
    record Token(int start,int end,Kind kind) {}

    final String label;
    private final Set<String> keywords,types;
    Syntax(String label,String words){this(label,words,"");}
    Syntax(String label,String words,String typeNames){
        this.label=label;
        keywords=new HashSet<>(Arrays.asList(words.split(" ")));
        types=new HashSet<>(Arrays.asList(typeNames.split(" ")));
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
    private static char next(String s,int i){
        while(i<s.length()&&(s.charAt(i)==' '||s.charAt(i)=='\t'))i++;
        return i<s.length()?s.charAt(i):0;
    }
    private Kind identifier(String s,int start,int end){
        char after=next(s,end);
        if(this==CONFIG&&(after==':'||after=='=')||this==XML&&after=='=')return Kind.KEY;
        if(this==SHELL&&after=='=')return Kind.VARIABLE;
        String token=s.substring(start,end);
        if(this==SQL)token=token.toLowerCase(Locale.ROOT);
        if(types.contains(token))return Kind.TYPE;
        if(keywords.contains(token))return Kind.KEYWORD;
        switch(token){
            case "true","false","null","nil","None","True","False": return Kind.LITERAL;
            case "undefined","NaN": if(this==JS)return Kind.LITERAL;
        }
        if(this==JSON||this==CONFIG||this==XML)return null;
        if(after=='(')return Kind.FUNCTION;
        if(this==SHELL||this==SQL)return null;
        if(start>0&&s.charAt(start-1)=='.')return Kind.KEY;
        if(Character.isUpperCase(s.charAt(start))){
            for(int i=start+1;i<end;i++)if(Character.isLowerCase(s.charAt(i)))return Kind.TYPE;
            return Kind.LITERAL;
        }
        return Kind.VARIABLE;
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
                char after=next(s,i);
                kind=(this==JSON&&after==':'||this==CONFIG&&(after==':'||after=='='))?Kind.KEY:Kind.STRING;
            }else if(this==SHELL&&c=='$'){
                if(i<n&&s.charAt(i)=='{'){
                    i++;
                    while(i<n&&s.charAt(i)!='}'&&s.charAt(i)!='\n')i++;
                    if(i<n&&s.charAt(i)=='}')i++;
                }else while(i<n&&word(s.charAt(i)))i++;
                kind=Kind.VARIABLE;
            }else if(Character.isDigit(c)){
                while(i<n&&(word(s.charAt(i))||s.charAt(i)=='.'&&i+1<n&&Character.isDigit(s.charAt(i+1))))i++;
                kind=Kind.NUMBER;
            }else if(word(c)){
                while(i<n&&(word(s.charAt(i))||(this==CONFIG||this==XML)&&"-.".indexOf(s.charAt(i))>=0))i++;
                kind=identifier(s,start,i);
            }else if(this==JSON||this==CONFIG){
                if("{}[]".indexOf(c)>=0)kind=Kind.OPERATOR;
            }else if(this!=XML&&"=+-*/%<>!&|^~?".indexOf(c)>=0){
                // Leave comment openers for the next pass, even immediately after '='.
                while(i<n&&"=+%<>!&|^~?".indexOf(s.charAt(i))>=0)i++;
                kind=Kind.OPERATOR;
            }
            if(kind!=null)tokens.add(new Token(start,i,kind));
        }
        return tokens;
    }
}
