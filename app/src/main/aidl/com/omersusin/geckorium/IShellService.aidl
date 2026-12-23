package com.omersusin.geckorium;

interface IShellService {
    String exec(String command);
    void destroy();
}
