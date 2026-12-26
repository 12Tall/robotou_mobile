package io.github.robotou.ssh;

/** Each scheme has dark and light inks. The application theme still owns the background. */
enum EditorColors {
    AURORA(R.string.colors_aurora,
            new Inks(0xffff98c3,0xff82ceff,0xffffdf84,0xffd4e5ff,0xff70e3df,0xff9ce79f,0xffffae70,0xffc6a1ff,0xffff8e85),
            new Inks(0xffa10d60,0xff1157a8,0xff805700,0xff213b63,0xff006765,0xff266b24,0xffa84204,0xff7137ae,0xffab2531)),
    OCEAN(R.string.colors_ocean,
            new Inks(0xff80c4ff,0xff6ce8ed,0xffa4ecbc,0xffd9edff,0xffbfa5ff,0xffaadeff,0xffffd484,0xffffa5cd,0xff86d9b9),
            new Inks(0xff1059ac,0xff006b78,0xff196a44,0xff233754,0xff6b3fb0,0xff17608c,0xff905300,0xff98225e,0xff006859)),
    SUNSET(R.string.colors_sunset,
            new Inks(0xffff937e,0xffffd568,0xffffa8d2,0xffffead6,0xffffb77f,0xffa6e3ad,0xff87dfee,0xffc9abff,0xffff91af),
            new Inks(0xffaa3325,0xff875600,0xff952365,0xff533629,0xff9b4808,0xff306929,0xff00687e,0xff6840a6,0xffb1194b)),
    ORCHID(R.string.colors_orchid,
            new Inks(0xffc4a1ff,0xffffa2db,0xff8de6ea,0xffe9e2ff,0xffa5c5ff,0xffffd392,0xff96e9bd,0xffff959b,0xffddb0ff),
            new Inks(0xff6e32ab,0xffa01b70,0xff006775,0xff3f2e61,0xff2e56ac,0xff8a5108,0xff126643,0xffae243b,0xff8a3894));

    private record Inks(int keyword,int function,int type,int variable,int key,int string,
                        int number,int literal,int operator) {}
    final int label;
    private final Inks dark,light;
    EditorColors(int label,Inks dark,Inks light){
        this.label=label;this.dark=dark;this.light=light;
    }
    int color(Syntax.Kind kind,Palette theme){
        Inks inks=theme==Palette.PAPER?light:dark;
        return switch(kind){
            case KEYWORD -> inks.keyword;
            case FUNCTION -> inks.function;
            case TYPE -> inks.type;
            case VARIABLE -> inks.variable;
            case KEY -> inks.key;
            case STRING -> inks.string;
            case NUMBER -> inks.number;
            case LITERAL -> inks.literal;
            case OPERATOR -> inks.operator;
            case COMMENT -> theme.mute;
        };
    }
}
