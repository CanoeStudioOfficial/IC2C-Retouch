package com.canoestudio.ic2cretouch;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppingEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(modid = Tags.MOD_ID, name = Tags.MOD_NAME, version = Tags.VERSION,
        dependencies = "after:ic2;before:crafttweaker")
public class IC2CRetouch {

    public static final Logger LOGGER = LogManager.getLogger(Tags.MOD_NAME);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(new RetouchHooks());
        LOGGER.info("IC2C-Retouch initialized.");
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        RetouchHooks.flushConfigsNow();
    }
}
