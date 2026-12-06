package cn.paperfly.workbench.activation;

final class ActivationPresentation {
    enum PrimaryAction { CONNECT,ENTER_WORKBENCH }
    private ActivationPresentation(){}
    /** Never paired and not connected another way: lead with pairing instead of reconnecting. */
    static boolean firstPairing(boolean paired,boolean ready){return !paired&&!ready;}
    static PrimaryAction primaryAction(boolean ready){return ready?PrimaryAction.ENTER_WORKBENCH:PrimaryAction.CONNECT;}
}
