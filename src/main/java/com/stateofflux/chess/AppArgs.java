package com.stateofflux.chess;

import com.beust.jcommander.Parameter;

public class AppArgs {
    private static final int BLACK_PLAYER_ORDER = 3;
    private static final int WHITE_DEPTH_ORDER = 4;
    private static final int BLACK_DEPTH_ORDER = 5;
    private static final int EVALUATOR_ORDER = 6;

    @Parameter(names={"--white-player", "-w"}, order = 2)
    public String whiteStrategy = "AlphaBetaPlayer";

    @Parameter(names={"--black-player", "-b"}, order = BLACK_PLAYER_ORDER)
    public String blackStrategy = "AlphaBetaPlayer";

    @Parameter(names={"--white-depth", "-wd"}, order = WHITE_DEPTH_ORDER)
    public int whiteDepth = 2;

    @Parameter(names={"--black-depth", "-bd"}, order = BLACK_DEPTH_ORDER)
    public int blackDepth = 2;

    @Parameter(names={"--evaluator", "-e"}, order = EVALUATOR_ORDER)
    public String evaluatorStrategy = "SimpleEvaluator";

    @Parameter(names={"--help", "-h"}, order = 1)
    public boolean askedForHelp = false;
}
